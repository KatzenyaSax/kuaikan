package top.katzenyasax.kuaikan.interaction.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import top.katzenyasax.kuaikan.common.api.CursorCodec;
import top.katzenyasax.kuaikan.common.api.PageResult;
import top.katzenyasax.kuaikan.common.api.Result;
import top.katzenyasax.kuaikan.common.error.BizException;
import top.katzenyasax.kuaikan.common.error.CommonErrorCode;
import top.katzenyasax.kuaikan.common.mq.InteractionChange;
import top.katzenyasax.kuaikan.common.mq.Topics;
import top.katzenyasax.kuaikan.common.outbox.OutboxEvent;
import top.katzenyasax.kuaikan.common.outbox.OutboxMapper;
import top.katzenyasax.kuaikan.interaction.domain.Interaction;
import top.katzenyasax.kuaikan.interaction.feign.ContentTargetClient;
import top.katzenyasax.kuaikan.interaction.feign.TargetView;
import top.katzenyasax.kuaikan.interaction.mapper.InteractionMapper;
import top.katzenyasax.kuaikan.interaction.web.dto.FavoriteItem;
import top.katzenyasax.kuaikan.interaction.web.dto.InteractionState;
import top.katzenyasax.kuaikan.interaction.web.dto.TargetCount;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class InteractionService {

    private static final Logger log = LoggerFactory.getLogger(InteractionService.class);

    private static final String SORT_MY_FAVORITES = "my-favorites";

    private static final int DEFAULT_LIMIT = 20;
    private static final int MAX_LIMIT = 50;

    private final InteractionMapper interactionMapper;
    private final OutboxMapper outboxMapper;
    private final ContentTargetClient targetClient;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate tx;

    public InteractionService(InteractionMapper interactionMapper,
                              OutboxMapper outboxMapper,
                              ContentTargetClient targetClient,
                              ObjectMapper objectMapper,
                              TransactionTemplate tx) {
        this.interactionMapper = interactionMapper;
        this.outboxMapper = outboxMapper;
        this.targetClient = targetClient;
        this.objectMapper = objectMapper;
        this.tx = tx;
    }

    /** 设为已赞 / 已收藏：远程校验目标在事务外，本地写事实 + outbox 包在短事务内 */
    public void add(Long userId, int kind, int targetType, Long targetId) {
        if (kind == Interaction.KIND_FAVORITE && targetType != Interaction.TARGET_POST) {
            throw new BizException(CommonErrorCode.PARAM_INVALID, "只能收藏帖子");
        }
        TargetView target = requireTarget(targetType, targetId);

        Interaction row = new Interaction();
        row.setUserId(userId);
        row.setKind(kind);
        row.setTargetType(targetType);
        row.setTargetId(targetId);
        row.setCreatedAt(LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS));

        tx.executeWithoutResult(status -> {
            if (interactionMapper.insertIgnore(row) == 1) {
                enqueue(InteractionChange.Change.ADDED, kind, targetType, targetId, userId, target.ownerId());
                log.info("新增互动 kind={} target={}:{} userId={}", kind, targetType, targetId, userId);
            }
        });
    }

    /**
     * 设为未赞 / 未收藏。幂等：本来就没有则不发事件。
     *
     * <b>先删本地事实，再问目标</b>（顺序与 P3 的 add 相反，理由有三个）：
     * <ol>
     *   <li>affectedRows == 0 就是"本来没有这条互动"，幂等返回即可，
     *       连一次 Feign 都不用发——重复点取消赞是常态。</li>
     *   <li>目标被删之后，用户唯一还能做的就是把它从「我的收藏」里清掉。
     *       如果取消也要求目标存在，那条占位行就成了死胡同
     *       （p55-social.md §7 的"已删帖灰色占位 + 取消收藏"直接失效）。</li>
     *   <li>减计数事件只是为了 content 的派生计数对账；目标都没了，
     *       那张帖子也不会再展示计数，跳过事件是正确的。</li>
     * </ol>
     *
     * <b>下游不可用时仍然抛 50300</b>：异常会让本事务回滚，
     * 不会出现"互动删了、计数没减"的中间态（与 P3 的语义保持一致）。
     */
    @Transactional
    public void remove(Long userId, int kind, int targetType, Long targetId) {
        if (interactionMapper.deleteByUnique(userId, kind, targetType, targetId) != 1) {
            // 本来就没赞/没收藏：幂等返回，不发事件、也不发无意义的跨服务调用
            return;
        }
        // 走到这里说明本地事实已删，必须保证计数侧也收到通知（或明确不需要通知）
        TargetView target = findTargetForRemove(targetType, targetId);
        if (target != null) {
            enqueue(InteractionChange.Change.REMOVED, kind, targetType, targetId, userId, target.ownerId());
        }
        log.info("取消互动 kind={} target={}:{} userId={} 目标已删除={}",
                kind, targetType, targetId, userId, target == null);
    }

    /** (目标类型, 目标 id) 的组合，仅本类内部使用 */
    private record TargetKey(int type, long id) {
    }

    /**
     * 批量查"我对这些目标是什么状态"（按目标类型拆分，走 uk_user_kind_target 覆盖索引）。
     */
    public List<InteractionState> states(Long userId, List<String> targets) {
        if (targets.isEmpty()) {
            return List.of();
        }
        final int max = 200;
        if (targets.size() > max) {
            throw new BizException(CommonErrorCode.PARAM_INVALID, "单次最多查询 " + max + " 个目标");
        }

        Set<TargetKey> keys = new LinkedHashSet<>(targets.size());
        Set<Long> postIds = new LinkedHashSet<>();
        Set<Long> commentIds = new LinkedHashSet<>();
        for (String raw : targets) {
            TargetKey k = parseTargetKey(raw);
            if (keys.add(k)) {
                if (k.type() == Interaction.TARGET_POST) {
                    postIds.add(k.id());
                } else {
                    commentIds.add(k.id());
                }
            }
        }

        Set<Long> postLiked = new HashSet<>();
        Set<Long> postFavorited = new HashSet<>();
        if (!postIds.isEmpty()) {
            for (InteractionMapper.UserTargetKind row :
                    interactionMapper.selectUserPostStates(userId, new ArrayList<>(postIds))) {
                if (row.kind() == Interaction.KIND_LIKE) {
                    postLiked.add(row.targetId());
                } else if (row.kind() == Interaction.KIND_FAVORITE) {
                    postFavorited.add(row.targetId());
                }
            }
        }

        Set<Long> commentLiked = commentIds.isEmpty()
                ? Set.of()
                : new HashSet<>(interactionMapper.selectUserCommentLikes(userId, new ArrayList<>(commentIds)));

        List<InteractionState> out = new ArrayList<>(keys.size());
        for (TargetKey k : keys) {
            if (k.type() == Interaction.TARGET_POST) {
                out.add(new InteractionState("post", k.id(),
                        postLiked.contains(k.id()), postFavorited.contains(k.id())));
            } else {
                out.add(new InteractionState("comment", k.id(),
                        commentLiked.contains(k.id()), false));
            }
        }
        return out;
    }

    /**
     * 这些目标的事实计数（走 idx_kind_target 覆盖索引 GROUP BY，无全表扫描/全行加载）。
     */
    public List<TargetCount> counts(List<String> targets) {
        if (targets.isEmpty()) {
            return List.of();
        }
        if (targets.size() > 200) {
            throw new BizException(CommonErrorCode.PARAM_INVALID, "单次最多查询 200 个目标");
        }

        Map<TargetKey, long[]> acc = new LinkedHashMap<>(targets.size());
        Set<Long> postIds = new LinkedHashSet<>();
        Set<Long> commentIds = new LinkedHashSet<>();
        for (String raw : targets) {
            TargetKey k = parseTargetKey(raw);
            acc.putIfAbsent(k, new long[]{0, 0});
            if (k.type() == Interaction.TARGET_POST) {
                postIds.add(k.id());
            } else {
                commentIds.add(k.id());
            }
        }

        if (!postIds.isEmpty()) {
            for (InteractionMapper.KindTargetCount row :
                    interactionMapper.countByTargetType(Interaction.TARGET_POST, new ArrayList<>(postIds))) {
                long[] slot = acc.get(new TargetKey(Interaction.TARGET_POST, row.targetId()));
                if (slot != null) {
                    if (row.kind() == Interaction.KIND_LIKE) {
                        slot[0] = row.cnt();
                    } else if (row.kind() == Interaction.KIND_FAVORITE) {
                        slot[1] = row.cnt();
                    }
                }
            }
        }
        if (!commentIds.isEmpty()) {
            for (InteractionMapper.KindTargetCount row :
                    interactionMapper.countByTargetType(Interaction.TARGET_COMMENT, new ArrayList<>(commentIds))) {
                long[] slot = acc.get(new TargetKey(Interaction.TARGET_COMMENT, row.targetId()));
                if (slot != null && row.kind() == Interaction.KIND_LIKE) {
                    slot[0] = row.cnt();
                }
            }
        }

        List<TargetCount> out = new ArrayList<>(acc.size());
        acc.forEach((k, v) -> out.add(new TargetCount(
                k.type() == Interaction.TARGET_POST ? "post" : "comment",
                k.id(), v[0], v[1])));
        return out;
    }

    private static TargetKey parseTargetKey(String raw) {
        int colon = raw.indexOf(':');
        if (colon <= 0 || colon == raw.length() - 1 || raw.indexOf(':', colon + 1) >= 0) {
            throw new BizException(CommonErrorCode.PARAM_INVALID, "targets 格式应为 post:1,comment:2");
        }
        String typeStr = raw.substring(0, colon);
        int type = switch (typeStr) {
            case "post" -> Interaction.TARGET_POST;
            case "comment" -> Interaction.TARGET_COMMENT;
            default -> throw new BizException(CommonErrorCode.PARAM_INVALID, "未知的目标类型");
        };
        long id;
        try {
            id = Long.parseLong(raw.substring(colon + 1));
        } catch (NumberFormatException e) {
            throw new BizException(CommonErrorCode.PARAM_INVALID, "目标 id 必须是数字");
        }
        return new TargetKey(type, id);
    }

    /**
     * 我的收藏（P5.5.3）。**只查得到本人的**。
     *
     * userId 由调用方从 UserContext 取：本方法没有"看别人的收藏"这种重载，
     * 也不接受外部传入的 userId —— 收藏在 CONTEXT.md 里是私密行为。
     *
     * 只返回 {@code (postId, createdAt)}：帖子摘要交给前端调 content 的
     * {@code POST /posts/batch} 批量补齐，interaction-service 不跨库也不回调 content
     * （ADR 0005）。已删帖在 batch 里自然缺席，前端据此渲染灰色占位。
     */
    public PageResult<FavoriteItem> myFavorites(Long userId, String cursor, Integer limit) {
        int size = normalizeLimit(limit);
        CursorCodec.Cursor c = CursorCodec.decode(cursor, SORT_MY_FAVORITES);
        LocalDateTime cursorAt = c == null ? null
                : LocalDateTime.ofInstant(Instant.ofEpochMilli(c.timestampMillis()),
                        ZoneId.systemDefault());
        Long cursorId = c == null ? null : c.id();

        // 多取一条用来判断有没有下一页，省掉一次 count
        List<Interaction> rows = interactionMapper.pageByUserKind(
                userId, Interaction.KIND_FAVORITE, Interaction.TARGET_POST,
                cursorAt, cursorId, size + 1);

        List<FavoriteItem> items = new ArrayList<>(Math.min(rows.size(), size));
        for (int i = 0; i < rows.size() && i < size; i++) {
            Interaction row = rows.get(i);
            items.add(new FavoriteItem(row.getTargetId(), row.getCreatedAt()));
        }

        String next = null;
        if (rows.size() > size) {
            Interaction last = rows.get(size - 1);
            next = CursorCodec.encode(SORT_MY_FAVORITES,
                    last.getCreatedAt().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
                    last.getId());
        }
        return PageResult.of(items, next);
    }

    private static int normalizeLimit(Integer limit) {
        if (limit == null || limit <= 0) {
            return DEFAULT_LIMIT;
        }
        return Math.min(limit, MAX_LIMIT);
    }

    // ---------------------------------------------------------------- 内部

    /**
     * 目标必须存在。失败一律 50300（沿用 P2.3 先例：这是必要的依赖，不是可选的增强）
     *
     * <b>只给写"新增互动"用</b>：点赞/收藏一个不存在的帖子仍然是错误。
     * 取消互动走 {@link #findTargetForRemove}——那里"目标不存在"不是错误。
     */
    private TargetView requireTarget(int targetType, Long targetId) {
        String type = targetType == Interaction.TARGET_POST ? "post" : "comment";
        Result<TargetView> result;
        try {
            result = targetClient.target(type, targetId);
        } catch (Exception e) {
            log.error("目标校验失败 type={} id={}", type, targetId, e);
            throw new BizException(CommonErrorCode.UPSTREAM_UNAVAILABLE);
        }
        if (result == null || result.data() == null) {
            log.error("目标校验返回空 body type={} id={}", type, targetId);
            throw new BizException(CommonErrorCode.UPSTREAM_UNAVAILABLE);
        }
        if (!result.data().exists()) {
            throw new BizException(targetType == Interaction.TARGET_POST
                    ? top.katzenyasax.kuaikan.common.error.ContentErrorCode.POST_NOT_FOUND
                    : top.katzenyasax.kuaikan.common.error.ContentErrorCode.COMMENT_NOT_FOUND);
        }
        return result.data();
    }

    /**
     * 取消互动时查目标："目标已删除"返回 null（调用方跳过减计数事件），
     * 其余异常照旧 50300 让事务回滚。
     *
     * 为什么不复用 {@link #requireTarget}：它把 exists == false 抛成 42001/42002，
     * 那正是"已删帖的收藏永远取消不掉"的成因。两条路径的语义本来就不同，
     * 硬揉成一个带开关的方法会让"新增必须存在、取消不必须"变成隐式约定。
     */
    private TargetView findTargetForRemove(int targetType, Long targetId) {
        String type = targetType == Interaction.TARGET_POST ? "post" : "comment";
        Result<TargetView> result;
        try {
            result = targetClient.target(type, targetId);
        } catch (Exception e) {
            // content 不可用：与 add 一样，宁可回滚也不能"互动删了、计数没减"
            log.error("取消互动时目标校验失败 type={} id={}", type, targetId, e);
            throw new BizException(CommonErrorCode.UPSTREAM_UNAVAILABLE);
        }
        if (result == null || result.data() == null) {
            log.error("取消互动时目标校验返回空 body type={} id={}", type, targetId);
            throw new BizException(CommonErrorCode.UPSTREAM_UNAVAILABLE);
        }
        if (!result.data().exists()) {
            log.info("取消互动时目标已删除，跳过减计数事件 type={} id={}", type, targetId);
            return null;
        }
        return result.data();
    }

    /**
     * 写 outbox。与事实写入在同一个事务里 —— 这是整个 outbox 模式的意义所在：
     * 事务提交 = 事件一定被记住，投递可以慢慢来、失败可以重试。
     */
    private void enqueue(InteractionChange.Change change, int kind, int targetType,
                         Long targetId, Long actorId, String ownerId) {
        InteractionChange event = new InteractionChange(
                UUID.randomUUID().toString(),
                System.currentTimeMillis(),
                change,
                kind == Interaction.KIND_LIKE ? InteractionChange.Kind.LIKE : InteractionChange.Kind.FAVORITE,
                String.valueOf(actorId),
                targetType == Interaction.TARGET_POST
                        ? InteractionChange.TargetType.POST : InteractionChange.TargetType.COMMENT,
                String.valueOf(targetId),
                ownerId);

        OutboxEvent row = new OutboxEvent();
        row.setEventId(event.eventId());
        row.setTopic(Topics.INTERACTION_CHANGED);
        try {
            row.setPayload(objectMapper.writeValueAsString(event));
        } catch (Exception e) {
            // 序列化失败说明契约本身有问题，不能静默吞掉：整个事务回滚
            throw new IllegalStateException("事件序列化失败", e);
        }
        row.setStatus(OutboxEvent.STATUS_PENDING);
        row.setRetryCount(0);
        row.setNextRetryAt(LocalDateTime.now());
        outboxMapper.insert(row);
    }
}
