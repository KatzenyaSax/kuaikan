package top.katzenyasax.kuaikan.common.mq;

/** 关注者的昵称和头像取自关注时的快照。取消关注不发事件。 */
public record UserFollowed(
        String eventId,
        long occurredAt,
        String followerId,
        String followeeId,
        String followerNickname,
        String followerAvatar
) {
}
