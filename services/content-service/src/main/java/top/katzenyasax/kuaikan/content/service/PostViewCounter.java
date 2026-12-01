package top.katzenyasax.kuaikan.content.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import top.katzenyasax.kuaikan.content.mapper.PostMapper;

import java.util.ArrayList;
import java.util.List;

@Service
public class PostViewCounter {

    private static final Logger log = LoggerFactory.getLogger(PostViewCounter.class);

    /** 每帖一个计数器 */
    private static final String KEY_PREFIX = "view:post:";
    /** 有未回写计数的帖子集合 */
    private static final String DIRTY_SET = "view:dirty";

    /** 单轮最多处理多少个帖子，避免一次 flush 太久 */
    private static final int FLUSH_BATCH = 500;

    private static final DefaultRedisScript<Long> RECORD_VIEW_SCRIPT = new DefaultRedisScript<>("""
            redis.call('INCR', KEYS[1])
            redis.call('SADD', KEYS[2], ARGV[1])
            return 1
            """, Long.class);

    @SuppressWarnings("rawtypes")
    private static final DefaultRedisScript<List> POP_BATCH_SCRIPT = new DefaultRedisScript<>("""
            local out = {}
            for i = 1, #ARGV do
              local id = ARGV[i]
              local v = redis.call('GETDEL', 'view:post:' .. id)
              redis.call('SREM', KEYS[1], id)
              if v then
                table.insert(out, id)
                table.insert(out, v)
              end
            end
            return out
            """, List.class);

    private final StringRedisTemplate redis;
    private final PostMapper postMapper;
    private final TransactionTemplate tx;

    public PostViewCounter(StringRedisTemplate redis, PostMapper postMapper, TransactionTemplate tx) {
        this.redis = redis;
        this.postMapper = postMapper;
        this.tx = tx;
    }

    /**
     * 记一次浏览（单次 Redis Lua RTT）。
     */
    public void recordView(Long postId) {
        if (postId == null) {
            return;
        }
        try {
            String idStr = String.valueOf(postId);
            redis.execute(RECORD_VIEW_SCRIPT, List.of(KEY_PREFIX + idStr, DIRTY_SET), idStr);
        } catch (DataAccessException e) {
            log.warn("浏览量计数失败（不影响浏览）postId={} 原因={}", postId, e.toString());
        }
    }

    /**
     * 把 Redis 里的增量批量回写到 MySQL（Lua 原子取走 + 单事务批量写库）。
     */
    @Scheduled(fixedDelayString = "${kuaikan.view.flush-interval:60s}")
    public void flush() {
        List<String> batchIds;
        try {
            batchIds = redis.opsForSet().randomMembers(DIRTY_SET, FLUSH_BATCH);
        } catch (DataAccessException e) {
            log.warn("浏览回写跳过：读不到脏集合 {}", e.toString());
            return;
        }
        if (batchIds == null || batchIds.isEmpty()) {
            return;
        }

        // 去重（randomMembers 可能返回重复元素）
        List<String> uniqueIds = batchIds.stream().distinct().toList();
        List<?> popped;
        try {
            popped = redis.execute(POP_BATCH_SCRIPT, List.of(DIRTY_SET), uniqueIds.toArray());
        } catch (DataAccessException e) {
            log.warn("浏览回写跳过：批量读取 Redis 失败 {}", e.toString());
            return;
        }
        if (popped == null || popped.isEmpty()) {
            return;
        }

        List<long[]> updates = new ArrayList<>(popped.size() / 2);
        for (int i = 0; i + 1 < popped.size(); i += 2) {
            try {
                long postId = Long.parseLong(String.valueOf(popped.get(i)));
                int delta = Integer.parseInt(String.valueOf(popped.get(i + 1)));
                if (delta > 0) {
                    updates.add(new long[]{postId, delta});
                }
            } catch (NumberFormatException ignored) {
                // 脏数据已在 Lua 中被 SREM
            }
        }
        if (updates.isEmpty()) {
            return;
        }
        try {
            tx.executeWithoutResult(status -> {
                for (long[] u : updates) {
                    postMapper.addViewCount(u[0], (int) u[1]);
                }
            });
            log.debug("浏览回写完成 {} 个帖子", updates.size());
        } catch (Exception e) {
            log.warn("浏览批量回写失败，丢弃 {} 个帖子增量 原因={}", updates.size(), e.toString());
        }
    }
}
