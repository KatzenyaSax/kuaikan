package top.katzenyasax.kuaikan.content.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import top.katzenyasax.kuaikan.common.api.CursorCodec;
import top.katzenyasax.kuaikan.common.api.Paging;
import top.katzenyasax.kuaikan.common.api.PageResult;
import top.katzenyasax.kuaikan.common.error.BizException;
import top.katzenyasax.kuaikan.common.error.CommonErrorCode;
import top.katzenyasax.kuaikan.common.error.ContentErrorCode;
import top.katzenyasax.kuaikan.common.mq.PostCreated;
import top.katzenyasax.kuaikan.common.mq.PostDeleted;
import top.katzenyasax.kuaikan.common.mq.Topics;
import top.katzenyasax.kuaikan.common.outbox.OutboxMapper;
import top.katzenyasax.kuaikan.content.config.ContentProperties;
import top.katzenyasax.kuaikan.content.domain.Post;
import top.katzenyasax.kuaikan.content.feign.CommunityMembershipClient;
import top.katzenyasax.kuaikan.content.mapper.PostMapper;
import top.katzenyasax.kuaikan.content.web.dto.BatchPostsRequest;
import top.katzenyasax.kuaikan.content.web.dto.CreatePostRequest;
import top.katzenyasax.kuaikan.content.web.dto.InternalSearchPostItem;
import top.katzenyasax.kuaikan.content.web.dto.PostDetail;
import top.katzenyasax.kuaikan.content.web.dto.PostPage;
import top.katzenyasax.kuaikan.content.web.dto.PostSummary;
import top.katzenyasax.kuaikan.content.web.dto.PostsByAuthorsRequest;

@Service
public class PostService {

    private static final Logger log = LoggerFactory.getLogger(PostService.class);

    /** 排序标记，编进游标。P5 若加热度排序，各排序各自解释自己的游标 */
    private static final String SORT_NEW = "post-new";

    /** 每种列表使用独立的游标标记。 */
    private static final String SORT_AUTHOR = "author-posts";

    /** 多作者时间线（/following 全部关注）的排序标记 */
    private static final String SORT_BY_AUTHORS = "authors-posts";

    /** 内部全量索引使用独立游标。 */
    private static final String SORT_SEARCH_INDEX = "post-search-index";

    /** 内部全量回填默认页大小（P6 方案 §4.3 的 200）；上限 500 防止一次拉爆内存 */
    private static final int DEFAULT_INDEX_LIMIT = 200;
    private static final int MAX_INDEX_LIMIT = 500;

    /** 收藏列表每次最多补齐一页帖子。 */
    private static final int MAX_BATCH_IDS = 50;

    private final PostMapper postMapper;
    private final CommunityMembershipClient membershipClient;
    private final ContentProperties contentProperties;
    private final OutboxMapper outboxMapper;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;

    public PostService(PostMapper postMapper,
                       CommunityMembershipClient membershipClient,
                       ContentProperties contentProperties,
                       OutboxMapper outboxMapper,
                       ObjectMapper objectMapper,
                       TransactionTemplate transactionTemplate) {
        this.postMapper = postMapper;
        this.membershipClient = membershipClient;
        this.contentProperties = contentProperties;
        this.outboxMapper = outboxMapper;
        this.objectMapper = objectMapper;
        this.transactionTemplate = transactionTemplate;
    }

    /** 先在事务外校验成员身份，再将帖子和事件一起提交。 */
    public PostDetail create(Long userId, CreatePostRequest req) {
        // 判断顺序钉在 MembershipGuard 里：41001 → 41006（被封禁）→ 41004
        MembershipGuard.requireCanWrite(membershipClient, req.communityId(), userId, "发帖", log);

        Post post = new Post();
        post.setCommunityId(req.communityId());
        // 作者只来自 UserContext，请求体里根本没有这个字段
        post.setAuthorId(userId);
        post.setTitle(req.title().trim());
        post.setBody(req.body());
        post.setStatus(Post.STATUS_NORMAL);

        transactionTemplate.executeWithoutResult(status -> {
            postMapper.insert(post);
            enqueuePostCreated(post);
        });

        log.info("帖子已发布 id={} communityId={} authorId={}",
                post.getId(), post.getCommunityId(), userId);
        return PostDetail.of(post);
    }

    /** 本人可删自己的帖子，删除他人的帖子需要社群管理员权限。 */
    public void delete(Long userId, Long postId) {
        Post post = postMapper.selectMetaById(postId);
        // 已删除的帖子对外一律「不存在」，不区分 404 与 403
        if (post == null) {
            throw new BizException(ContentErrorCode.POST_NOT_FOUND);
        }
        // 权限在前、状态在后：非作者对一条已删帖子也该拿到 40300，
        // 而不是因为「反正已经删了」拿到静默成功
        if (!post.getAuthorId().equals(userId)) {
            // 下游不可用 → 50300（宁可删不了，也不放不确定的人过）
            MembershipGuard.requireCommunityAdmin(membershipClient, post.getCommunityId(), userId,
                    "删帖", "只能删除自己的帖子，或由社群管理员删除", log);
        }
        // 不用 @Transactional：同类自调用不走代理，注解会静默失效（见 CommentService.create）。
        // 用 TransactionTemplate 显式开事务，事务里只有本地 SQL
        transactionTemplate.executeWithoutResult(status -> softDelete(post, userId));
    }

    /** 事务边界：只有本地 SQL —— 软删 + outbox，没有任何远程调用 */
    private void softDelete(Post post, Long userId) {
        Long postId = post.getId();
        if (post.getStatus() == null || post.getStatus() != Post.STATUS_NORMAL) {
            return; // 幂等：已经删过了，重复删不报错也不重复发事件
        }
        if (postMapper.softDelete(postId) == 0) {
            // 并发下另一个事务刚删掉：本事务没改到行，也就不该发第二个事件
            log.info("删帖未改到行（已被并发删除），跳过事件 postId={} userId={}", postId, userId);
            return;
        }

        PostDeleted event = new PostDeleted(
                UUID.randomUUID().toString(),
                System.currentTimeMillis(),
                String.valueOf(postId));
        outboxMapper.enqueue(Topics.POST_DELETED, event.eventId(), event, objectMapper);

        log.info("帖子已删除 id={} operatorId={}", postId, userId);
    }

    /** 全站最新帖。首页"最新帖子"用，游客可读 */
    public List<PostSummary> listLatest(Integer limit) {
        return postMapper.latestPosts(Paging.normalizeLimit(limit)).stream().map(PostSummary::of).toList();
    }

    public PostDetail getById(Long postId) {
        Post post = postMapper.selectById(postId);
        // 已删除的帖子对外一律"不存在"，不区分 404 与 403 ——
        // 区分了就等于告诉外界"这篇帖子曾经存在"
        if (post == null || Post.STATUS_NORMAL != post.getStatus()) {
            throw new BizException(ContentErrorCode.POST_NOT_FOUND);
        }
        return PostDetail.of(post);
    }

    /**
     * 记一次分享，返回新的分享数。
     *
     * 直接 UPDATE 而不是走 Redis 缓冲：分享是低频动作（一次点击一次写），
     * 没有浏览那种"热点帖每秒几千次"的问题。**不要为了统一而统一**。
     */
    @org.springframework.transaction.annotation.Transactional
    public long recordShare(Long postId) {
        Post meta = postMapper.selectMetaById(postId);
        if (meta == null || meta.getStatus() == null || Post.STATUS_NORMAL != meta.getStatus()) {
            throw new BizException(ContentErrorCode.POST_NOT_FOUND);
        }
        postMapper.incrementShareCount(postId);
        Long freshCount = postMapper.selectShareCount(postId);
        return freshCount == null ? 0 : freshCount;
    }

    /** 按社群或作者查询，当前只支持最新排序。 */
    public PostPage list(Long communityId, Long authorId, String sort, String cursor, Integer limit) {
        // 二选一，且必须选一个。两者都空 = 没说要查谁的帖子；两者都传 = 调用方
        // 以为能做交集（本接口不支持）。两种都是调用方写错，统一 40010，不静默挑一个。
        if (communityId == null && authorId == null) {
            throw new BizException(CommonErrorCode.PARAM_INVALID, "必须指定 communityId 或 authorId");
        }
        if (communityId != null && authorId != null) {
            throw new BizException(CommonErrorCode.PARAM_INVALID, "communityId 与 authorId 只能二选一");
        }

        String effectiveSort = (sort == null || sort.isBlank()) ? "new" : sort;
        if (!"new".equals(effectiveSort)) {
            throw new BizException(CommonErrorCode.PARAM_INVALID, "暂不支持该排序方式");
        }
        int size = Paging.normalizeLimit(limit);
        return (authorId != null)
                ? authorPage(authorId, cursor, size)
                : communityPage(communityId, cursor, size);
    }

    private PostPage authorPage(Long authorId, String cursor, int size) {
        CursorCodec.Cursor c = CursorCodec.decode(cursor, SORT_AUTHOR);
        List<Post> rows = (c == null)
                ? postMapper.firstPageByAuthor(authorId, size + 1)
                : postMapper.pageAfterByAuthor(authorId, Paging.fromMillis(c.timestampMillis()), c.id(), size + 1);
        return toPage(rows, size, SORT_AUTHOR);
    }

    /** 社群时间线的分页部分（P2 既有行为：游标标记与 SQL 均未改动） */
    private PostPage communityPage(Long communityId, String cursor, int size) {
        CursorCodec.Cursor c = CursorCodec.decode(cursor, SORT_NEW);
        // 多取一条用来判断有没有下一页，省掉一次 count 查询
        List<Post> rows = (c == null)
                ? postMapper.firstPage(communityId, size + 1)
                : postMapper.pageAfter(communityId, Paging.fromMillis(c.timestampMillis()), c.id(), size + 1);
        return toPage(rows, size, SORT_NEW);
    }

    /** 没有关注任何作者时直接返回空页。 */
    public PostPage listByAuthors(PostsByAuthorsRequest req) {
        List<Long> authorIds = parseIds(req.authorIds(), contentProperties.getMaxAuthorIds(), "作者");
        if (authorIds.isEmpty()) {
            return new PostPage(List.of(), null);
        }
        int size = Paging.normalizeLimit(req.limit());
        CursorCodec.Cursor c = CursorCodec.decode(req.cursor(), SORT_BY_AUTHORS);
        List<Post> rows = (c == null)
                ? postMapper.firstPageByAuthors(authorIds, size + 1)
                : postMapper.pageAfterByAuthors(authorIds, Paging.fromMillis(c.timestampMillis()), c.id(), size + 1);
        return toPage(rows, size, SORT_BY_AUTHORS);
    }

    /** 仅返回可见帖子。收藏页会将缺席的 ID 显示为已删帖。 */
    public List<PostSummary> batch(BatchPostsRequest req) {
        List<Long> ids = parseIds(req.ids(), MAX_BATCH_IDS, "帖子");
        if (ids.isEmpty()) {
            return List.of();
        }
        return postMapper.selectByIdsNormal(ids).stream().map(PostSummary::of).toList();
    }

    /** 忽略空值，按首次出现顺序去重，非法 ID 直接报错。 */
    private List<Long> parseIds(List<String> raw, int max, String label) {
        Set<Long> unique = new LinkedHashSet<>();
        if (raw == null) {
            return List.of();
        }
        for (String part : raw) {
            if (part == null || part.isBlank()) {
                continue;
            }
            long id;
            try {
                id = Long.parseLong(part.trim());
            } catch (NumberFormatException e) {
                throw new BizException(CommonErrorCode.PARAM_INVALID, label + " id 里含非法值");
            }
            if (id <= 0) {
                throw new BizException(CommonErrorCode.PARAM_INVALID, label + " id 里含非法值");
            }
            unique.add(id);
            if (unique.size() > max) {
                throw new BizException(CommonErrorCode.PARAM_INVALID,
                        "单次最多查询 " + max + " 个" + label);
            }
        }
        return new ArrayList<>(unique);
    }

    /** 搜索重建按 ID 取可见帖子，使用单独的批量上限。 */
    public PageResult<InternalSearchPostItem> indexPage(String cursor, Integer limit) {
        int size = normalizeIndexLimit(limit);
        CursorCodec.Cursor c = CursorCodec.decode(cursor, SORT_SEARCH_INDEX);
        List<Post> rows = postMapper.indexPage(c == null ? null : c.id(), size + 1);

        List<InternalSearchPostItem> items = new ArrayList<>();
        for (int i = 0; i < rows.size() && i < size; i++) {
            items.add(InternalSearchPostItem.of(rows.get(i)));
        }
        String next = null;
        if (rows.size() > size) {
            Post last = rows.get(size - 1);
            next = CursorCodec.encode(SORT_SEARCH_INDEX, Paging.toMillis(last.getCreatedAt()), last.getId());
        }
        return PageResult.of(items, next);
    }

    /** 把「多取的那一条」剥掉，并按同一套排序标记编下一页游标 */
    private static PostPage toPage(List<Post> rows, int size, String sort) {
        List<PostSummary> items = new ArrayList<>();
        for (int i = 0; i < rows.size() && i < size; i++) {
            items.add(PostSummary.of(rows.get(i)));
        }
        String next = null;
        if (rows.size() > size) {
            Post last = rows.get(size - 1);
            next = CursorCodec.encode(sort, Paging.toMillis(last.getCreatedAt()), last.getId());
        }
        return new PostPage(items, next);
    }

    private static int normalizeIndexLimit(Integer limit) {
        if (limit == null || limit <= 0) {
            return DEFAULT_INDEX_LIMIT;
        }
        return Math.min(limit, MAX_INDEX_LIMIT);
    }

    /** 索引使用发布时的完整正文快照。 */
    private void enqueuePostCreated(Post post) {
        PostCreated event = new PostCreated(
                UUID.randomUUID().toString(),
                System.currentTimeMillis(),
                String.valueOf(post.getId()),
                String.valueOf(post.getCommunityId()),
                String.valueOf(post.getAuthorId()),
                post.getTitle(),
                post.getBody(),
                Paging.toMillis(post.getCreatedAt()));
        outboxMapper.enqueue(Topics.POST_CREATED, event.eventId(), event, objectMapper);
    }
}
