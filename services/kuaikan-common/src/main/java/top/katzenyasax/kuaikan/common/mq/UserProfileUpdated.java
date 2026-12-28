package top.katzenyasax.kuaikan.common.mq;

/** 用户改名后，搜索服务更新昵称缓存和历史帖子索引。 */
public record UserProfileUpdated(
        String eventId,
        long occurredAt,
        String userId,
        String nickname
) {
}
