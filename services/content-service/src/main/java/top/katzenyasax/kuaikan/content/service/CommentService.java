package top.katzenyasax.kuaikan.content.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import top.katzenyasax.kuaikan.common.api.CursorCodec;
import top.katzenyasax.kuaikan.common.api.Paging;
import top.katzenyasax.kuaikan.common.error.BizException;
import top.katzenyasax.kuaikan.common.error.CommonErrorCode;
import top.katzenyasax.kuaikan.common.error.ContentErrorCode;
import top.katzenyasax.kuaikan.common.mq.CommentCreated;
import top.katzenyasax.kuaikan.common.mq.Topics;
import top.katzenyasax.kuaikan.common.outbox.OutboxMapper;
import top.katzenyasax.kuaikan.content.domain.Comment;
import top.katzenyasax.kuaikan.content.domain.Post;
import top.katzenyasax.kuaikan.content.feign.CommunityMembershipClient;
import top.katzenyasax.kuaikan.content.mapper.CommentMapper;
import top.katzenyasax.kuaikan.content.mapper.PostMapper;
import top.katzenyasax.kuaikan.content.web.dto.CommentPage;
import top.katzenyasax.kuaikan.content.web.dto.CommentView;
import top.katzenyasax.kuaikan.content.web.dto.MentionView;
import top.katzenyasax.kuaikan.content.web.dto.CreateCommentRequest;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** 评论数和回复数随评论在本地提交，点赞数由互动事件异步更新。 */
@Service
public class CommentService {

    private static final Logger log = LoggerFactory.getLogger(CommentService.class);

    /** 各列表使用独立游标，时间序和热度序不能混用。 */
    private static final String SORT_TOP = "comment-top";
    /** 热度序一级评论。**必须与时间序用不同的标记**：跨排序复用游标会被明确拒绝 */
    private static final String SORT_TOP_HOT = "comment-top-hot";
    private static final String SORT_REPLIES = "comment-replies";

    private final CommentMapper commentMapper;
    private final PostMapper postMapper;
    private final CommunityMembershipClient membershipClient;
    private final OutboxMapper outboxMapper;
    private final ObjectMapper objectMapper;
    private final MentionResolver mentionResolver;
    private final TransactionTemplate transactionTemplate;

    public CommentService(CommentMapper commentMapper,
                          PostMapper postMapper,
                          CommunityMembershipClient membershipClient,
                          OutboxMapper outboxMapper,
                          ObjectMapper objectMapper,
                          MentionResolver mentionResolver,
                          TransactionTemplate transactionTemplate) {
        this.commentMapper = commentMapper;
        this.postMapper = postMapper;
        this.membershipClient = membershipClient;
        this.outboxMapper = outboxMapper;
        this.objectMapper = objectMapper;
        this.mentionResolver = mentionResolver;
        this.transactionTemplate = transactionTemplate;
    }

    /** 远程成员校验和提及解析在事务外完成，只有 persist 中的本地写入占用事务。 */
    public CommentView create(Long userId, Long postId, CreateCommentRequest req) {
        Post post = requirePost(postId);
        MembershipGuard.requireCanWrite(membershipClient, post.getCommunityId(), userId, "发评论", log);

        String body = req.body().trim();
        // 尽力而为：解析失败只会让 @ 不是蓝色链接，评论照发
        List<MentionView> mentions = mentionResolver.resolve(body, post.getCommunityId());

        // 用 TransactionTemplate 显式开事务，而不是把 @Transactional 放到本类的另一个方法上：
        // 同类自调用不走代理，@Transactional 会**静默失效**，事务根本没开。
        // 这类 bug 平时看不出来，出问题时才发现写入没有原子性。
        return transactionTemplate.execute(status -> persist(post, userId, body, req, mentions));
    }

    /** 事务边界只包含本地 SQL —— 不留任何远程调用 */
    private CommentView persist(Post post, Long userId, String body,
                                CreateCommentRequest req, List<MentionView> mentions) {
        Long postId = post.getId();
        Comment comment = new Comment();
        comment.setPostId(postId);
        comment.setAuthorId(userId);
        comment.setBody(body);
        comment.setLikeCount(0);
        comment.setReplyCount(0);
        comment.setStatus(Comment.STATUS_NORMAL);
        comment.setMentions(mentionResolver.toJson(mentions));

        Long rootId = null;
        if (req.replyToCommentId() != null) {
            Comment parent = commentMapper.selectById(req.replyToCommentId());
            // 父评论必须存在、未删除、且属于同一个帖子。
            // 校验"同一个帖子"是为了防止用 A 帖的评论 id 往 B 帖里插回复，
            // 那样 root 关系会跨帖，列表查询就串了。
            if (parent == null
                    || parent.getStatus() != Comment.STATUS_NORMAL
                    || !parent.getPostId().equals(postId)) {
                throw new BizException(ContentErrorCode.COMMENT_NOT_FOUND);
            }
            // 两级平铺：不管嵌套多深，root 永远是那条一级评论
            rootId = parent.getRootCommentId() != null ? parent.getRootCommentId() : parent.getId();
            comment.setRootCommentId(rootId);
            comment.setReplyToCommentId(parent.getId());
            // 快照："我当时回复的是谁"。父评论作者删号后仍应显示"回复 @某人"
            comment.setReplyToUserId(parent.getAuthorId());
        }

        commentMapper.insert(comment);
        postMapper.incrementCommentCountAndTouch(postId,
                LocalDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS));
        if (rootId != null) {
            commentMapper.incrementReplyCount(rootId);
        }

        enqueueCommentCreated(post, comment, mentions);

        log.info("评论已发布 id={} postId={} rootId={} authorId={}",
                comment.getId(), postId, rootId, userId);
        return CommentView.of(comment, mentions);
    }

    public CommentPage listTopLevel(Long postId, String sort, String cursor, Integer limit) {
        requirePost(postId);
        int size = Paging.normalizeLimit(limit);
        String effective = (sort == null || sort.isBlank()) ? "time" : sort.trim().toLowerCase();

        if ("hot".equals(effective)) {
            return listTopLevelHot(postId, cursor, size);
        }
        if (!"time".equals(effective)) {
            throw new BizException(CommonErrorCode.PARAM_INVALID, "sort 只能是 time 或 hot");
        }

        CursorCodec.Cursor c = CursorCodec.decode(cursor, SORT_TOP);
        List<Comment> rows = (c == null)
                ? commentMapper.topFirstPage(postId, size + 1)
                : commentMapper.topPageAfter(postId, Paging.fromMillis(c.timestampMillis()), c.id(), size + 1);
        return page(rows, size, SORT_TOP);
    }

    /** 热度相同时按时间和 ID 排序。 */
    private CommentPage listTopLevelHot(Long postId, String cursor, int size) {
        CursorCodec.ScoredCursor c = CursorCodec.decodeScored(cursor, SORT_TOP_HOT);

        List<Comment> rows = (c == null)
                ? commentMapper.topFirstPageHot(postId, size + 1)
                : commentMapper.topPageAfterHot(postId, c.score(), Paging.fromMillis(c.timestampMillis()),
                        c.id(), size + 1);

        return page(rows, size, SORT_TOP_HOT);
    }

    /** 某个一级评论下的回复，按时间正序（两级平铺，不再嵌套） */
    public CommentPage listReplies(Long rootCommentId, String cursor, Integer limit) {
        Comment root = commentMapper.selectById(rootCommentId);
        if (root == null || root.getStatus() == Comment.STATUS_HIDDEN) {
            throw new BizException(ContentErrorCode.COMMENT_NOT_FOUND);
        }
        int size = Paging.normalizeLimit(limit);
        CursorCodec.Cursor c = CursorCodec.decode(cursor, SORT_REPLIES);

        List<Comment> rows = (c == null)
                ? commentMapper.replyFirstPage(rootCommentId, size + 1)
                : commentMapper.replyPageAfter(rootCommentId, Paging.fromMillis(c.timestampMillis()), c.id(), size + 1);

        return page(rows, size, SORT_REPLIES);
    }

    /** 作者可删自己的评论，删除他人评论须校验社群管理员权限。 */
    public void delete(Long userId, Long commentId) {
        Comment comment = commentMapper.selectById(commentId);
        if (comment == null || comment.getStatus() == Comment.STATUS_HIDDEN) {
            throw new BizException(ContentErrorCode.COMMENT_NOT_FOUND);
        }
        if (!comment.getAuthorId().equals(userId)) {
            Post post = postMapper.selectMetaById(comment.getPostId());
            if (post == null) {
                // 拿不到 communityId 就无法证明管理员身份；不允许删
                throw new BizException(CommonErrorCode.FORBIDDEN,
                        "只能删除自己的评论，或由社群管理员删除");
            }
            // 下游不可用 → 50300（宁可删不了，也不放不确定的人过）
            MembershipGuard.requireCommunityAdmin(membershipClient, post.getCommunityId(), userId,
                    "删评论", "只能删除自己的评论，或由社群管理员删除", log);
        }
        // 同类自调用不走代理，@Transactional 会静默失效：用 TransactionTemplate 显式开事务
        transactionTemplate.executeWithoutResult(status -> remove(comment, userId));
    }

    /** 事务边界：只有本地 SQL —— 删行/tombstone + 计数扣减，没有远程调用 */
    private void remove(Comment comment, Long userId) {
        Long commentId = comment.getId();
        if (comment.getStatus() == Comment.STATUS_DELETED) {
            return; // 幂等：已删除，重复删不报错
        }

        boolean hasReplies = comment.getReplyCount() != null && comment.getReplyCount() > 0;
        if (hasReplies) {
            commentMapper.softDelete(commentId);
        } else {
            commentMapper.deleteById(commentId);
        }
        postMapper.decrementCommentCount(comment.getPostId());

        Long rootId = comment.getRootCommentId();
        if (rootId != null) {
            commentMapper.decrementReplyCount(rootId);
            // 主楼是 tombstone 且最后一条回复刚被删掉 → 连主楼一起清理
            Comment root = commentMapper.selectById(rootId);
            if (root != null
                    && root.getStatus() == Comment.STATUS_DELETED
                    && (root.getReplyCount() == null || root.getReplyCount() == 0)) {
                commentMapper.deleteById(rootId);
                postMapper.decrementCommentCount(root.getPostId());
                log.info("tombstone 已无回复，一并物理删除 rootId={}", rootId);
            }
        }

        log.info("评论已删除 id={} 软删={} operatorId={}", commentId, hasReplies, userId);
    }

    /** 评论热度。与 Mapper 里的排序表达式必须一致，改一处就要改另一处 */
    private static long hotScore(Comment c) {
        long like = c.getLikeCount() == null ? 0 : c.getLikeCount();
        long reply = c.getReplyCount() == null ? 0 : c.getReplyCount();
        return like + reply;
    }

    private CommentPage page(List<Comment> rows, int size, String sort) {
        List<CommentView> items = new ArrayList<>();
        for (int i = 0; i < rows.size() && i < size; i++) {
            Comment row = rows.get(i);
            items.add(CommentView.of(row, mentionResolver.fromJson(row.getMentions())));
        }
        String next = null;
        if (rows.size() > size) {
            Comment last = rows.get(size - 1);
            long millis = Paging.toMillis(last.getCreatedAt());
            next = SORT_TOP_HOT.equals(sort)
                    ? CursorCodec.encodeScored(sort, hotScore(last), millis, last.getId())
                    : CursorCodec.encode(sort, millis, last.getId());
        }
        return new CommentPage(items, next);
    }

    private Post requirePost(Long postId) {
        Post post = postMapper.selectMetaById(postId);
        if (post == null || post.getStatus() != Post.STATUS_NORMAL) {
            throw new BizException(ContentErrorCode.POST_NOT_FOUND);
        }
        return post;
    }

    /** 评论通知使用发布时的正文摘录。 */
    private void enqueueCommentCreated(Post post, Comment comment, List<MentionView> mentions) {
        List<String> mentionUserIds = mentions == null || mentions.isEmpty()
                ? List.of()
                : mentions.stream().map(MentionView::userId).toList();

        CommentCreated event = new CommentCreated(
                UUID.randomUUID().toString(),
                System.currentTimeMillis(),
                String.valueOf(comment.getAuthorId()),
                String.valueOf(comment.getId()),
                String.valueOf(comment.getPostId()),
                String.valueOf(post.getCommunityId()),
                String.valueOf(post.getAuthorId()),
                comment.getReplyToUserId() == null ? null : String.valueOf(comment.getReplyToUserId()),
                comment.getRootCommentId() == null ? null : String.valueOf(comment.getRootCommentId()),
                mentionUserIds,
                excerpt(comment.getBody()));

        outboxMapper.enqueue(Topics.COMMENT_CREATED, event.eventId(), event, objectMapper);
    }

    /** 消息快照只要一小段，不需要整篇正文 */
    private static String excerpt(String body) {
        if (body == null) {
            return null;
        }
        String flat = body.strip();
        return flat.length() <= 120 ? flat : flat.substring(0, 120) + "…";
    }
}
