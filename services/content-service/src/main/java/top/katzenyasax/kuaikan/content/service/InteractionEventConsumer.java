package top.katzenyasax.kuaikan.content.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import top.katzenyasax.kuaikan.common.mq.InteractionChange;
import top.katzenyasax.kuaikan.content.domain.ConsumeLog;
import top.katzenyasax.kuaikan.content.mapper.ConsumeLogMapper;
import top.katzenyasax.kuaikan.content.domain.Comment;
import top.katzenyasax.kuaikan.content.mapper.CommentMapper;
import top.katzenyasax.kuaikan.content.mapper.CountProjectionMapper;
import top.katzenyasax.kuaikan.content.mapper.PostMapper;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/** 消费去重记录和计数更新在同一事务内提交，重投时按事件和消费者去重。 */
@Service
public class InteractionEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(InteractionEventConsumer.class);

    /** 消费者标识。将来 search-service 消费同一批事件时用另一个名字，各记各的 */
    public static final String CONSUMER = "content-like-count";

    private final ConsumeLogMapper consumeLogMapper;
    private final CountProjectionMapper projectionMapper;
    private final PostMapper postMapper;
    private final CommentMapper commentMapper;
    private final ObjectMapper objectMapper;

    public InteractionEventConsumer(ConsumeLogMapper consumeLogMapper,
                                    CountProjectionMapper projectionMapper,
                                    PostMapper postMapper,
                                    CommentMapper commentMapper,
                                    ObjectMapper objectMapper) {
        this.consumeLogMapper = consumeLogMapper;
        this.projectionMapper = projectionMapper;
        this.postMapper = postMapper;
        this.commentMapper = commentMapper;
        this.objectMapper = objectMapper;
    }

    /** 已消费的事件也返回 true，false 让 MQ 重投。 */
    @Transactional
    public boolean handle(String rawPayload) {
        InteractionChange event;
        try {
            event = objectMapper.readValue(rawPayload, InteractionChange.class);
        } catch (Exception e) {
            // 无法解析时记录并确认，避免同一条坏消息反复重试。
            log.error("事件反序列化失败，丢弃 payload={}", rawPayload, e);
            return true;
        }

        ConsumeLog row = new ConsumeLog();
        row.setEventId(event.eventId());
        row.setConsumer(CONSUMER);
        row.setCreatedAt(LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS));
        if (consumeLogMapper.insertIgnore(row) == 0) {
            log.info("重复投递，已忽略 eventId={}", event.eventId());
            return true;
        }

        Long targetId = Long.parseLong(event.targetId());
        int delta = event.change() == InteractionChange.Change.ADDED ? 1 : -1;
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS);

        int rows = switch (event.kind()) {
            case LIKE -> event.targetType() == InteractionChange.TargetType.POST
                    ? projectionMapper.applyPostLikeAndTouch(targetId, delta, now)
                    : projectionMapper.applyCommentLike(targetId, delta);
            case FAVORITE -> projectionMapper.applyPostFavoriteAndTouch(targetId, delta, now);
        };
        if (rows == 0) {
            log.warn("计数未更新（目标不存在或已在下界）eventId={} target={}:{}",
                    event.eventId(), event.targetType(), targetId);
        }
        if (event.targetType() == InteractionChange.TargetType.COMMENT) {
            touchCommentPost(targetId, now);
        } else if (rows == 0) {
            touchPostDirect(targetId, now);
        }
        log.info("事件已消费 eventId={} kind={} change={} target={}:{}",
                event.eventId(), event.kind(), event.change(), event.targetType(), targetId);
        return true;
    }

    private void touchCommentPost(Long commentId, LocalDateTime now) {
        try {
            Long postId = commentMapper.selectPostIdById(commentId);
            if (postId != null) {
                postMapper.touchLastInteraction(postId, now);
            }
        } catch (Exception e) {
            log.warn("刷新 last_interaction_at 失败 target=COMMENT:{} 原因={}",
                    commentId, e.toString());
        }
    }

    private void touchPostDirect(Long postId, LocalDateTime now) {
        try {
            postMapper.touchLastInteraction(postId, now);
        } catch (Exception e) {
            log.warn("刷新 last_interaction_at 失败 target=POST:{} 原因={}",
                    postId, e.toString());
        }
    }
}
