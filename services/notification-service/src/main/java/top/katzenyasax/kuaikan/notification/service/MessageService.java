package top.katzenyasax.kuaikan.notification.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import top.katzenyasax.kuaikan.common.mq.CommentCreated;
import top.katzenyasax.kuaikan.common.mq.InteractionChange;
import top.katzenyasax.kuaikan.common.mq.UserBanned;
import top.katzenyasax.kuaikan.common.mq.UserFollowed;
import top.katzenyasax.kuaikan.notification.domain.Message;
import top.katzenyasax.kuaikan.notification.mapper.MessageMapper;
import top.katzenyasax.kuaikan.notification.service.SnapshotService.Actor;
import top.katzenyasax.kuaikan.notification.service.SnapshotService.Target;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 通知由来源事件生成，按接收人和事件 ID 去重。 */
@Service
public class MessageService {

    private static final Logger log = LoggerFactory.getLogger(MessageService.class);

    private static final int EXCERPT_MAX = 120;

    private final MessageMapper messageMapper;
    private final SnapshotService snapshotService;
    private final ObjectMapper objectMapper;
    private final SseService sseService;
    private final TransactionTemplate tx;

    /**
     * FOLLOW 的 24h 同人冷却窗口（P5.5.1）。默认 PT24H，可被 Nacos 覆盖
     * （验收要测"取关再关注 24h 内只收 1 条"，测试窗口得能调小）。
     */
    private final Duration followCooldown;

    public MessageService(MessageMapper messageMapper,
                          SnapshotService snapshotService,
                          ObjectMapper objectMapper,
                          SseService sseService,
                          TransactionTemplate tx,
                          @Value("${kuaikan.notification.follow-cooldown:PT24H}") Duration followCooldown) {
        this.messageMapper = messageMapper;
        this.snapshotService = snapshotService;
        this.objectMapper = objectMapper;
        this.sseService = sseService;
        this.tx = tx;
        this.followCooldown = followCooldown;
    }

    /**
     * 处理一条互动事件：远程 Feign 快照查询在事务外执行，不占用 HikariCP 连接。
     */
    public boolean onInteractionChanged(String rawPayload) {
        InteractionChange event;
        try {
            event = objectMapper.readValue(rawPayload, InteractionChange.class);
        } catch (Exception e) {
            log.error("互动事件反序列化失败，丢弃 payload={}", rawPayload, e);
            return true;
        }

        if (event.kind() == InteractionChange.Kind.FAVORITE) {
            return true;
        }
        if (event.change() == InteractionChange.Change.REMOVED) {
            return true;
        }
        Long actorId = parse(event.actorId());
        Long ownerId = parse(event.targetOwnerId());
        if (actorId != null && actorId.equals(ownerId)) {
            return true;
        }
        if (ownerId == null) {
            log.error("互动事件缺少 targetOwnerId，丢弃 eventId={}", event.eventId());
            return true;
        }

        Actor actor = snapshotService.actor(actorId);
        Target target = snapshotService.target(event.targetType().name(), parse(event.targetId()));
        if (target.ownerId() != null && !target.ownerId().equals(ownerId)) {
            log.warn("事件 ownerId 与目标实际作者不一致 eventId={} event={} actual={}",
                    event.eventId(), ownerId, target.ownerId());
        }
        String communityName = resolveCommunityNameQuietly(target.communityId());

        Message row = new Message();
        row.setUserId(ownerId);
        row.setType(Message.TYPE_LIKE);
        row.setSourceEventId(event.eventId());
        row.setActorId(actorId);
        row.setActorNickname(actor.nickname());
        row.setActorAvatar(actor.avatarUrl());
        row.setTargetType(Message.TARGET_POST.equals(event.targetType().name())
                ? Message.TARGET_POST : Message.TARGET_COMMENT);
        row.setTargetId(parse(event.targetId()));
        row.setTargetTitle(SnapshotService.trim(target.title(), 255));
        row.setExcerpt(trimExcerpt(target.excerpt()));
        fillNavigationWithName(row, target.postId(), communityName,
                isCommentTarget(event) ? parse(event.targetId()) : null, null);
        row.setCreatedAt(LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS));

        Boolean inserted = tx.execute(s -> messageMapper.insertIgnore(row) == 1);
        if (!Boolean.TRUE.equals(inserted)) {
            log.info("重复投递，已忽略 eventId={}", event.eventId());
            return true;
        }
        sseService.pushNewMessage(ownerId, String.valueOf(row.getId()), row.getType());
        log.info("消息已落库 userId={} type=LIKE actor={} eventId={}",
                ownerId, actor.nickname(), event.eventId());
        return true;
    }

    /** 事务提交后才推送，避免客户端读到未提交的消息。 */
    private void pushAfterCommit(Long userId, Message row) {
        String messageId = String.valueOf(row.getId());
        String type = row.getType();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    sseService.pushNewMessage(userId, messageId, type);
                }
            });
        } else {
            // 没有事务上下文时直接推（正常路径不会走到这里）
            sseService.pushNewMessage(userId, messageId, type);
        }
    }

    /** 排除本人。同一人既被评论又被提及时，只发评论通知。 */
    public boolean onCommentCreated(String rawPayload) {
        CommentCreated event;
        try {
            event = objectMapper.readValue(rawPayload, CommentCreated.class);
        } catch (Exception e) {
            log.error("评论事件反序列化失败，丢弃 payload={}", rawPayload, e);
            return true;
        }

        Long actorId = parse(event.actorId());
        Long postAuthorId = parse(event.postAuthorId());
        Long replyToUserId = parse(event.replyToUserId());

        Map<Long, String> recipients = new LinkedHashMap<>();
        if (postAuthorId != null) {
            recipients.put(postAuthorId, Message.TYPE_COMMENT);
        }
        if (replyToUserId != null) {
            recipients.putIfAbsent(replyToUserId, Message.TYPE_COMMENT);
        }
        for (String mention : event.mentionUserIds() == null ? List.<String>of() : event.mentionUserIds()) {
            Long id = parse(mention);
            if (id != null) {
                recipients.putIfAbsent(id, Message.TYPE_MENTION);
            }
        }
        if (actorId != null) {
            recipients.remove(actorId);
        }
        if (recipients.isEmpty()) {
            return true;
        }

        // 快照与社群名在事务外一次性解析（不再在收件人循环里重复调用）
        Actor actor = snapshotService.actor(actorId);
        Long postId = parse(event.postId());
        Target target = snapshotService.target("POST", postId);
        String communityName = resolveCommunityNameQuietly(parse(event.communityId()));
        Long commentId = parse(event.commentId());
        Long rootCommentId = parse(event.rootCommentId());
        String targetTitle = SnapshotService.trim(target.title(), 255);
        String excerpt = trimExcerpt(event.excerpt());
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS);

        List<Message> inserted = new java.util.ArrayList<>(recipients.size());
        tx.executeWithoutResult(s -> {
            for (Map.Entry<Long, String> e : recipients.entrySet()) {
                Message row = new Message();
                row.setUserId(e.getKey());
                row.setType(e.getValue());
                row.setSourceEventId(event.eventId());
                row.setActorId(actorId);
                row.setActorNickname(actor.nickname());
                row.setActorAvatar(actor.avatarUrl());
                row.setTargetType(Message.TARGET_POST);
                row.setTargetId(postId);
                row.setTargetTitle(targetTitle);
                row.setExcerpt(excerpt);
                fillNavigationWithName(row, postId, communityName, commentId, rootCommentId);
                row.setCreatedAt(now);
                if (messageMapper.insertIgnore(row) == 1) {
                    inserted.add(row);
                }
            }
        });
        for (Message row : inserted) {
            sseService.pushNewMessage(row.getUserId(), String.valueOf(row.getId()), row.getType());
        }
        log.info("评论消息已落库 postId={} actor={} 接收人={} 新建={}",
                event.postId(), actor.nickname(), recipients.size(), inserted.size());
        return true;
    }

    private static boolean isCommentTarget(InteractionChange event) {
        return event.targetType() == InteractionChange.TargetType.COMMENT;
    }

    private String resolveCommunityNameQuietly(Long communityId) {
        if (communityId == null) {
            return null;
        }
        try {
            return snapshotService.communityName(communityId);
        } catch (Exception e) {
            log.warn("社群名解析失败，本条消息没有跳转 communityId={} 原因={}", communityId, e.toString());
            return null;
        }
    }

    private static void fillNavigationWithName(Message row, Long postId, String communityName,
                                               Long commentId, Long rootCommentId) {
        row.setPostId(postId);
        row.setCommentId(commentId);
        row.setRootCommentId(rootCommentId);
        row.setCommunityName(communityName);
    }

    /** 未读五类。没出现过的类型补 0，让前端不用判 undefined */
    public Unread unread(Long userId) {
        List<MessageMapper.TypeCount> rows = messageMapper.countUnreadByType(userId);
        long like = 0;
        long comment = 0;
        long mention = 0;
        long follow = 0;
        long system = 0;
        for (MessageMapper.TypeCount r : rows) {
            long n = r.cnt();
            switch (r.type()) {
                case Message.TYPE_LIKE -> like = n;
                case Message.TYPE_COMMENT -> comment = n;
                case Message.TYPE_MENTION -> mention = n;
                case Message.TYPE_FOLLOW -> follow = n;
                case Message.TYPE_SYSTEM -> system = n;
                default -> {
                    // 未知类型不参与统计，但不能抛：多一个类型不该让整个接口挂掉
                }
            }
        }
        return new Unread(like, comment, mention, follow, system,
                like + comment + mention + follow + system);
    }

    /** 自关注或冷却期内重复关注直接确认，不落库也不推送。昵称、头像来自事件快照。 */
    @Transactional
    public boolean onUserFollowed(String rawPayload) {
        UserFollowed event;
        try {
            event = objectMapper.readValue(rawPayload, UserFollowed.class);
        } catch (Exception e) {
            log.error("关注事件反序列化失败，丢弃 payload={}", rawPayload, e);
            return true;
        }

        Long followerId = parse(event.followerId());
        Long followeeId = parse(event.followeeId());
        if (followerId == null || followeeId == null) {
            // 载荷缺 id 是生产端 bug，重投没用
            log.error("关注事件缺少 id，丢弃 eventId={}", event.eventId());
            return true;
        }
        // ① 自抑制
        if (followerId.equals(followeeId)) {
            return true;
        }

        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS);
        // ② 24h 冷却：命中即跳过落库与推流，但**正常 ACK**
        if (messageMapper.existsRecentFollow(followeeId, followerId, now.minus(followCooldown)) != null) {
            log.info("关注消息在冷却窗口内，已跳过 userId={} actor={} cooldown={}",
                    followeeId, followerId, followCooldown);
            return true;
        }

        Message row = new Message();
        row.setUserId(followeeId);
        row.setType(Message.TYPE_FOLLOW);
        row.setSourceEventId(event.eventId());
        row.setActorId(followerId);
        row.setActorNickname(clamp(event.followerNickname(), 64));
        row.setActorAvatar(clamp(event.followerAvatar(), 512));
        // 目标是「人」，跳转直接用 actorId → /u/{actorId}。
        // 没有 postId / commentId / communityName：关注消息不指向内容
        row.setTargetType(Message.TARGET_USER);
        row.setTargetId(followerId);
        row.setCreatedAt(now);

        // ③ 幂等：同一事件重投不会产生第二条
        if (messageMapper.insertIgnore(row) == 0) {
            log.info("重复投递，已忽略 eventId={}", event.eventId());
            return true;
        }
        pushAfterCommit(followeeId, row);
        log.info("关注消息已落库 userId={} actor={} eventId={}",
                followeeId, event.followerNickname(), event.eventId());
        return true;
    }

    /** 系统通知没有操作人。被封用户解封后可查看原因。 */
    @Transactional
    public boolean onUserBanned(String rawPayload) {
        UserBanned event;
        try {
            event = objectMapper.readValue(rawPayload, UserBanned.class);
        } catch (Exception e) {
            log.error("封禁事件反序列化失败，丢弃 payload={}", rawPayload, e);
            return true;
        }
        Long userId = parse(event.userId());
        if (userId == null) {
            log.error("封禁事件缺少 userId，丢弃 eventId={}", event.eventId());
            return true;
        }

        Message row = new Message();
        row.setUserId(userId);
        row.setType(Message.TYPE_SYSTEM);
        row.setSourceEventId(event.eventId());
        row.setActorId(null);
        row.setExcerpt(SnapshotService.trim(event.reason(), EXCERPT_MAX));
        row.setCreatedAt(LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS));

        if (messageMapper.insertIgnore(row) == 0) {
            log.info("重复投递，已忽略 eventId={}", event.eventId());
            return true;
        }
        pushAfterCommit(userId, row);
        log.info("系统消息已落库 userId={} reason={}", userId, event.reason());
        return true;
    }

    /**
     * 标记单条已读。点开一条消息时调用。
     *
     * <b>幂等</b>：已经读过、或者 id 不属于当前用户，都返回 0 而不是报错。
     * 点开消息是一个"顺手"的动作，不该因为它失败而挡住跳转。
     */
    @Transactional
    public int markRead(Long userId, Long messageId) {
        return messageMapper.markRead(userId, messageId,
                LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS));
    }

    /**
     * 全部已读。
     *
     * <b>没有竞态</b>：并发到达的新消息要么落在 UPDATE 之前（一起被标已读，一致），
     * 要么落在之后（保持未读，一致）。Redis 计数器方案的 SET 0 会把它抹掉。
     */
    @Transactional
    public int markAllRead(Long userId) {
        return messageMapper.markAllRead(userId, LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS));
    }

    /**
     * 五类未读 + 总数。顺序与抽屉 Tab 一致（点赞 / 评论 / @ / 关注 / 系统）。
     *
     * 注意：{@code UnreadView} 为了向后兼容把 {@code follow} 追加在 {@code system} 之后，
     * 两份记录的字段顺序**故意不同**，别按位置互传。
     */
    public record Unread(long like, long comment, long mention, long follow, long system, long total) {
    }

    private static String trimExcerpt(String text) {
        return SnapshotService.trim(text, EXCERPT_MAX);
    }

    /** 按列宽截断，不追加会占用列宽的省略号。 */
    private static String clamp(String text, int max) {
        if (text == null) {
            return null;
        }
        String flat = text.strip();
        if (flat.isEmpty()) {
            return null;
        }
        return flat.length() <= max ? flat : flat.substring(0, max);
    }

    private static Long parse(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            // 载荷里的 id 是字符串（见 InteractionChange 的注释）。解析不了就是坏数据，
            // 重投没用，当缺失处理。
            return null;
        }
    }
}
