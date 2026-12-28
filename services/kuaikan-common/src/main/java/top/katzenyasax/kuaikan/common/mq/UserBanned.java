package top.katzenyasax.kuaikan.common.mq;

/** 封禁原因用于生成被封用户的系统通知。 */
public record UserBanned(
        String eventId,
        long occurredAt,
        String userId,
        String reason
) {
}
