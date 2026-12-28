package top.katzenyasax.kuaikan.common.mq;

/**
 * 互动事件由内容和通知服务共享。重投保留 eventId，雪花 ID 用字符串，时间用毫秒。
 * 通知只处理新增的赞，收藏属于私密行为。
 * {@code targetOwnerId} 仅在 {@link Change#ADDED} 时保证非空，{@link Change#REMOVED}
 * 走纯本地短事务不回查内容服务，该字段可为 {@code null}。
 */
public record InteractionChange(
        String eventId,
        long occurredAt,
        Change change,
        Kind kind,
        String actorId,
        TargetType targetType,
        String targetId,
        String targetOwnerId
) {

    public enum Change { ADDED, REMOVED }

    public enum Kind { LIKE, FAVORITE }

    public enum TargetType { POST, COMMENT }
}
