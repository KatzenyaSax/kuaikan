package top.katzenyasax.kuaikan.interaction.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import top.katzenyasax.kuaikan.common.api.CursorCodec;
import top.katzenyasax.kuaikan.common.api.Paging;
import top.katzenyasax.kuaikan.common.api.PageResult;
import top.katzenyasax.kuaikan.common.api.Result;
import top.katzenyasax.kuaikan.common.error.BizException;
import top.katzenyasax.kuaikan.common.error.CommonErrorCode;
import top.katzenyasax.kuaikan.common.error.ContentErrorCode;
import top.katzenyasax.kuaikan.common.mq.InteractionChange;
import top.katzenyasax.kuaikan.common.mq.Topics;
import top.katzenyasax.kuaikan.common.outbox.OutboxMapper;
import top.katzenyasax.kuaikan.interaction.domain.Interaction;
import top.katzenyasax.kuaikan.interaction.feign.ContentTargetClient;
import top.katzenyasax.kuaikan.interaction.feign.TargetView;
import top.katzenyasax.kuaikan.interaction.mapper.InteractionMapper;
import top.katzenyasax.kuaikan.interaction.web.dto.FavoriteItem;
import top.katzenyasax.kuaikan.interaction.web.dto.InteractionState;
import top.katzenyasax.kuaikan.interaction.web.dto.TargetCount;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class InteractionService {

    private static final Logger log = LoggerFactory.getLogger(InteractionService.class);

    private static final String SORT_MY_FAVORITES = "my-favorites";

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
        TargetView target = fetchTarget(targetType, targetId);
        if (!target.exists()) {
            throw new BizException(targetType == Interaction.TARGET_POST
                    ? ContentErrorCode.POST_NOT_FOUND : ContentErrorCode.COMMENT_NOT_FOUND);
        }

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

    /** 已删帖也允许取消收藏。查目标失败时回滚删除，避免漏发计数变更。 */
    @Transactional
    public void remove(Long userId, int kind, int targetType, Long targetId) {
        if (interactionMapper.deleteByUnique(userId, kind, targetType, targetId) != 1) {
            return;
        }
        TargetView target = fetchTarget(targetType, targetId);
        if (target.exists()) {
            enqueue(InteractionChange.Change.REMOVED, kind, targetType, targetId, userId, target.ownerId());
        }
        log.info("取消互动 kind={} target={}:{} userId={} 目标已删除={}",
                kind, targetType, targetId, userId, !target.exists());
    }

    private record TargetKey(int type, long id) {
        String typeName() {
            return type == Interaction.TARGET_POST ? "post" : "comment";
        }
    }

    // 先限制原始请求大小，再按首次出现的顺序去重。帖子和评论可以有相同的 ID。
    private static List<TargetKey> parseTargets(List<String> targets) {
        if (targets.size() > 200) {
            throw new BizException(CommonErrorCode.PARAM_INVALID, "单次最多查询 200 个目标");
        }
        return targets.stream().map(InteractionService::parseTargetKey).distinct().toList();
    }

    private static List<Long> idsOfType(List<TargetKey> keys, int type) {
        return keys.stream().filter(key -> key.type() == type).map(TargetKey::id).toList();
    }

    public List<InteractionState> states(Long userId, List<String> targets) {
        List<TargetKey> keys = parseTargets(targets);
        List<Long> postIds = idsOfType(keys, Interaction.TARGET_POST);
        List<Long> commentIds = idsOfType(keys, Interaction.TARGET_COMMENT);

        Set<Long> postLiked = new HashSet<>();
        Set<Long> postFavorited = new HashSet<>();
        if (!postIds.isEmpty()) {
            for (InteractionMapper.UserTargetKind row :
                    interactionMapper.selectUserPostStates(userId, postIds)) {
                if (row.kind() == Interaction.KIND_LIKE) {
                    postLiked.add(row.targetId());
                } else if (row.kind() == Interaction.KIND_FAVORITE) {
                    postFavorited.add(row.targetId());
                }
            }
        }

        Set<Long> commentLiked = commentIds.isEmpty()
                ? Set.of()
                : new HashSet<>(interactionMapper.selectUserCommentLikes(userId, commentIds));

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

    public List<TargetCount> counts(List<String> targets) {
        List<TargetKey> keys = parseTargets(targets);
        Map<TargetKey, Long> likes = new HashMap<>();
        Map<TargetKey, Long> favorites = new HashMap<>();
        for (int type : List.of(Interaction.TARGET_POST, Interaction.TARGET_COMMENT)) {
            List<Long> ids = idsOfType(keys, type);
            if (ids.isEmpty()) {
                continue;
            }
            for (var row : interactionMapper.countByTargetType(type, ids)) {
                TargetKey key = new TargetKey(type, row.targetId());
                if (row.kind() == Interaction.KIND_LIKE) {
                    likes.put(key, row.cnt());
                } else if (type == Interaction.TARGET_POST && row.kind() == Interaction.KIND_FAVORITE) {
                    favorites.put(key, row.cnt());
                }
            }
        }

        // GROUP BY 不返回零计数行，对账仍需要这些目标。
        return keys.stream().map(key -> new TargetCount(key.typeName(), key.id(),
                likes.getOrDefault(key, 0L), favorites.getOrDefault(key, 0L))).toList();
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

    /** 只返回当前用户的收藏。前端批量补齐帖子摘要，已删帖保留占位。 */
    public PageResult<FavoriteItem> myFavorites(Long userId, String cursor, Integer limit) {
        int size = Paging.normalizeLimit(limit);
        CursorCodec.Cursor c = CursorCodec.decode(cursor, SORT_MY_FAVORITES);
        LocalDateTime cursorAt = c == null ? null
                : Paging.fromMillis(c.timestampMillis());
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
                    Paging.toMillis(last.getCreatedAt()),
                    last.getId());
        }
        return PageResult.of(items, next);
    }

    private TargetView fetchTarget(int targetType, Long targetId) {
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
        return result.data();
    }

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

        outboxMapper.enqueue(Topics.INTERACTION_CHANGED, event.eventId(), event, objectMapper);
    }
}
