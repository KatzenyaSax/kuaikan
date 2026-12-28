package top.katzenyasax.kuaikan.search.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import top.katzenyasax.kuaikan.common.api.PageResult;
import top.katzenyasax.kuaikan.common.api.Result;
import top.katzenyasax.kuaikan.search.chunk.MarkdownChunker;
import top.katzenyasax.kuaikan.search.config.SearchProperties;
import top.katzenyasax.kuaikan.search.embedding.EmbeddingClient;
import top.katzenyasax.kuaikan.search.es.ElasticsearchGateway;
import top.katzenyasax.kuaikan.search.es.IndexNames;
import top.katzenyasax.kuaikan.search.es.NoteChunkDocument;
import top.katzenyasax.kuaikan.search.es.PostChunkDocument;
import top.katzenyasax.kuaikan.search.es.PostDocument;
import top.katzenyasax.kuaikan.search.feign.AiNoteClient;
import top.katzenyasax.kuaikan.search.feign.ContentIndexClient;
import top.katzenyasax.kuaikan.search.feign.dto.InternalSearchPostItemView;
import top.katzenyasax.kuaikan.search.web.dto.RebuildResult;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.LongSupplier;

/**
 * 先填充新索引再原子切换读写别名。重建期间的增量仍会写入旧索引，
 * 因此应在低峰执行，必要时重建补齐。
 */
@Service
public class SearchRebuildService {

    private static final Logger log = LoggerFactory.getLogger(SearchRebuildService.class);

    /** 防御下游异常时死循环。10 万页 × 200 = 2000 万帖，远超实际规模 */
    private static final int MAX_PAGES = 100_000;

    private final ElasticsearchGateway es;
    private final DirectoryService directory;
    private final ContentIndexClient contentClient;
    private final SearchProperties props;
    private final MarkdownChunker chunker;
    private final EmbeddingClient embeddingClient;
    private final AiNoteClient aiNoteClient;
    private final SearchService searchService;

    public SearchRebuildService(ElasticsearchGateway es,
                                DirectoryService directory,
                                ContentIndexClient contentClient,
                                SearchProperties props,
                                MarkdownChunker chunker,
                                EmbeddingClient embeddingClient,
                                AiNoteClient aiNoteClient,
                                SearchService searchService) {
        this.es = es;
        this.directory = directory;
        this.contentClient = contentClient;
        this.props = props;
        this.chunker = chunker;
        this.embeddingClient = embeddingClient;
        this.aiNoteClient = aiNoteClient;
        this.searchService = searchService;
    }

    public RebuildResult rebuild() {
        long start = System.currentTimeMillis();
        String index = es.newIndexName();
        es.createIndex(index);
        return rebuild(index, IndexNames.READ_ALIAS, IndexNames.WRITE_ALIAS, start,
                () -> loadPosts(index, false));
    }

    public RebuildResult rebuildPostChunks() {
        long start = System.currentTimeMillis();
        String index = IndexNames.physicalPostChunkIndexNow();
        es.createPostChunkIndex(index);
        return rebuild(index, IndexNames.POST_CHUNK_READ, IndexNames.POST_CHUNK_WRITE, start,
                () -> loadPosts(index, true));
    }

    public RebuildResult ensureNoteChunkIndex() {
        long start = System.currentTimeMillis();
        String index = IndexNames.physicalNoteChunkIndexNow();
        es.createNoteChunkIndex(index);
        return rebuild(index, IndexNames.NOTE_CHUNK_READ, IndexNames.NOTE_CHUNK_WRITE, start,
                () -> loadAllNoteChunks(index));
    }

    private RebuildResult rebuild(String index, String readAlias, String writeAlias,
                                  long start, LongSupplier load) {
        log.info("重建开始 index={}", index);
        Set<String> oldIndices = new LinkedHashSet<>();
        long indexed;
        try {
            es.setRefreshInterval(index, "-1");
            indexed = load.getAsLong();
            es.setRefreshInterval(index, "1s");
            es.refresh(index);

            oldIndices.addAll(es.indicesOfAlias(readAlias));
            oldIndices.addAll(es.indicesOfAlias(writeAlias));
            oldIndices.remove(index);
            es.switchAliases(index, oldIndices, readAlias, writeAlias);
        } catch (RuntimeException e) {
            log.warn("重建失败，清理新索引 index={}", index, e);
            es.deleteIndexQuietly(index);
            throw e;
        }

        // 切换成功后新索引已对外服务，清理失败也不能再删除它。
        if (IndexNames.POST_CHUNK_READ.equals(readAlias)) {
            searchService.evictRelatedCache();
        }
        oldIndices.forEach(es::deleteIndexQuietly);
        long elapsed = System.currentTimeMillis() - start;
        log.info("重建完成 index={} indexed={} elapsedMs={} 旧索引={}", index, indexed, elapsed, oldIndices);
        return new RebuildResult(index, indexed, elapsed);
    }

    private long loadAllNoteChunks(String index) {
        long indexed = 0;
        String cursor = null;
        for (int page = 0; page < MAX_PAGES; page++) {
            Result<PageResult<AiNoteClient.InternalNoteView>> result = aiNoteClient.batchNotes(cursor, 100);
            PageResult<AiNoteClient.InternalNoteView> body = result == null ? null : result.data();
            if (body == null || body.items() == null || body.items().isEmpty()) {
                break;
            }

            record PendingNoteChunk(AiNoteClient.InternalNoteView note, MarkdownChunker.Chunk chunk) {}
            List<PendingNoteChunk> pending = new ArrayList<>();
            List<String> texts = new ArrayList<>();
            for (AiNoteClient.InternalNoteView note : body.items()) {
                if (!note.exists() || !note.enabled()) {
                    continue;
                }
                for (MarkdownChunker.Chunk c : chunker.chunk(note.title(), note.content())) {
                    pending.add(new PendingNoteChunk(note, c));
                    texts.add(c.text());
                }
            }
            if (!pending.isEmpty()) {
                List<float[]> vectors = embeddingClient.embed(texts);
                List<NoteChunkDocument> docs = new ArrayList<>(pending.size());
                for (int i = 0; i < pending.size(); i++) {
                    PendingNoteChunk p = pending.get(i);
                    docs.add(new NoteChunkDocument(
                            p.note().noteId() + "_" + p.chunk().index(),
                            p.note().noteId(),
                            p.note().ownerId(),
                            p.chunk().index(),
                            p.note().title(),
                            p.chunk().text(),
                            vectors.get(i),
                            p.note().updatedAt()));
                }
                indexed += es.bulkIndexNoteChunks(index, docs);
            }
            if (!body.hasMore() || body.nextCursor() == null || body.nextCursor().isBlank()) {
                break;
            }
            cursor = body.nextCursor();
        }
        return indexed;
    }

    private long loadPosts(String index, boolean chunks) {
        int pageSize = Math.max(1, props.rebuildPageSize());
        long indexed = 0;
        String cursor = null;

        for (int page = 0; page < MAX_PAGES; page++) {
            Result<PageResult<InternalSearchPostItemView>> result =
                    contentClient.posts(cursor, pageSize);
            PageResult<InternalSearchPostItemView> body = result == null ? null : result.data();
            if (body == null) {
                throw new IllegalStateException("全量拉帖返回空 body cursor=" + cursor);
            }
            List<InternalSearchPostItemView> items = body.items();
            if (items == null || items.isEmpty()) {
                break;
            }

            List<PostDocument> posts = toDocuments(items);
            int written = chunks
                    ? es.bulkIndexPostChunks(index, toChunkDocuments(posts))
                    : es.bulkIndex(index, posts);
            indexed += written;
            log.debug("重建写入一批 index={} page={} 本批={} 累计={}", index, page, written, indexed);

            if (!body.hasMore() || body.nextCursor() == null || body.nextCursor().isBlank()) {
                break;
            }
            cursor = body.nextCursor();
        }
        return indexed;
    }

    private List<PostChunkDocument> toChunkDocuments(List<PostDocument> posts) {
        record PendingChunk(PostDocument post, MarkdownChunker.Chunk chunk) {}
        List<PendingChunk> pending = new ArrayList<>();
        for (PostDocument post : posts) {
            for (var chunk : chunker.chunk(post.title(), post.body())) {
                pending.add(new PendingChunk(post, chunk));
            }
        }
        List<String> texts = pending.stream().map(p -> p.chunk().text()).toList();
        List<float[]> vectors = embeddingClient.embed(texts);
        List<PostChunkDocument> docs = new ArrayList<>(pending.size());
        for (int i = 0; i < pending.size(); i++) {
            PendingChunk p = pending.get(i);
            PostDocument post = p.post();
            docs.add(new PostChunkDocument(
                    post.postId() + "_" + p.chunk().index(),
                    post.postId(),
                    post.communityId(),
                    post.authorId(),
                    p.chunk().index(),
                    post.title(),
                    p.chunk().text(),
                    post.authorNickname(),
                    post.communityName(),
                    vectors.get(i),
                    post.createdAt()));
        }
        return docs;
    }

    /** 按页批量补齐作者昵称和社群名，供关键词与向量索引使用。 */
    private List<PostDocument> toDocuments(List<InternalSearchPostItemView> items) {
        Set<Long> authorIds = new LinkedHashSet<>();
        Set<Long> communityIds = new LinkedHashSet<>();
        for (InternalSearchPostItemView item : items) {
            authorIds.add(item.authorId());
            communityIds.add(item.communityId());
        }

        Map<Long, String> nicknames = directory.nicknames(authorIds);
        Map<Long, String> communityNames = directory.communityNames(communityIds);

        List<PostDocument> docs = new ArrayList<>(items.size());
        for (InternalSearchPostItemView item : items) {
            docs.add(new PostDocument(
                    String.valueOf(item.postId()),
                    String.valueOf(item.communityId()),
                    String.valueOf(item.authorId()),
                    item.title(),
                    item.body(),
                    nicknames.getOrDefault(item.authorId(), DirectoryService.DELETED_NICKNAME),
                    communityNames.getOrDefault(item.communityId(), DirectoryService.MISSING_COMMUNITY),
                    item.createdAt()));
        }
        return docs;
    }
}
