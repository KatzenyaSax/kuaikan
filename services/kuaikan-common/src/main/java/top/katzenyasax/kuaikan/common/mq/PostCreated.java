package top.katzenyasax.kuaikan.common.mq;

/** 正文随发帖事件一起保存。搜索服务据此建索引，createdAt 和 occurredAt 都是毫秒值。 */
public record PostCreated(
        String eventId,
        long occurredAt,
        String postId,
        String communityId,
        String authorId,
        String title,
        String body,
        long createdAt
) {
}
