package top.katzenyasax.kuaikan.common.mq;

/** 搜索服务按 postId 删除索引，重投时保留原 eventId。 */
public record PostDeleted(
        String eventId,
        long occurredAt,
        String postId
) {
}
