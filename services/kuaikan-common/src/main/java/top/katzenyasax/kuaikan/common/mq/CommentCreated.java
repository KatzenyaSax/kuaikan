package top.katzenyasax.kuaikan.common.mq;

import java.util.List;

/** 通知使用发布时的摘录和已验证的提及名单。回复通过 rootCommentId 定位需要展开的评论。 */
public record CommentCreated(
        String eventId,
        long occurredAt,
        String actorId,
        String commentId,
        String postId,
        String communityId,
        String postAuthorId,
        String replyToUserId,
        String rootCommentId,
        List<String> mentionUserIds,
        String excerpt
) {
}
