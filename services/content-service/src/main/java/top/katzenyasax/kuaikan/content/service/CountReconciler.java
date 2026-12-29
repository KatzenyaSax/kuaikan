package top.katzenyasax.kuaikan.content.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import top.katzenyasax.kuaikan.common.api.Result;
import top.katzenyasax.kuaikan.content.config.ReconcileSchedulerConfig;
import top.katzenyasax.kuaikan.content.feign.InteractionCountClient;
import top.katzenyasax.kuaikan.content.feign.TargetCountView;
import top.katzenyasax.kuaikan.content.mapper.CountReconcileMapper;
import top.katzenyasax.kuaikan.content.mapper.CountReconcileMapper.CountRow;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

@Service
public class CountReconciler {

    private static final Logger log = LoggerFactory.getLogger(CountReconciler.class);

    private static final int BATCH = 200;

    private final CountReconcileMapper mapper;
    private final InteractionCountClient countClient;
    private final TransactionTemplate tx;
    private final int maxConsecutiveFailures;
    private final AtomicBoolean running = new AtomicBoolean(false);

    public CountReconciler(CountReconcileMapper mapper,
                           InteractionCountClient countClient,
                           TransactionTemplate tx,
                           @Value("${kuaikan.reconcile.max-consecutive-failures:3}") int maxConsecutiveFailures) {
        this.mapper = mapper;
        this.countClient = countClient;
        this.tx = tx;
        this.maxConsecutiveFailures = Math.max(1, maxConsecutiveFailures);
    }

    @Scheduled(
            cron = "${kuaikan.reconcile.cron:0 0 3 * * *}",
            scheduler = ReconcileSchedulerConfig.BEAN_NAME
    )
    public void scheduled() {
        try {
            reconcileAll();
        } catch (Exception e) {
            log.error("定时对账失败", e);
        }
    }

    /** 按 ID 分页读内容库，向互动服务批量查询事实计数。每批只写回有差异的行。 */
    public Map<String, Object> reconcileAll() {
        if (!running.compareAndSet(false, true)) {
            log.warn("对账已在运行中，跳过本次触发");
            Map<String, Object> skipped = new LinkedHashMap<>();
            skipped.put("skipped", true);
            skipped.put("fixed", 0);
            skipped.put("elapsedMs", 0);
            return skipped;
        }
        long start = System.currentTimeMillis();
        RunState state = new RunState();
        try {
            reconcile("post", state);
            if (!state.aborted) {
                reconcile("comment", state);
            }
        } finally {
            running.set(false);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("fixed", state.fixed);
        result.put("scanned", state.scanned);
        result.put("failedBatches", state.failedBatches);
        result.put("aborted", state.aborted);
        result.put("elapsedMs", (int) (System.currentTimeMillis() - start));
        if (state.aborted) {
            log.warn("对账提前中止 {}", result);
        } else {
            log.info("对账完成 {}", result);
        }
        return result;
    }

    private void reconcile(String type, RunState state) {
        boolean posts = type.equals("post");
        long cursor = 0;
        while (true) {
            if (Thread.currentThread().isInterrupted()) {
                state.aborted = true;
                log.warn("对账线程收到中断信号，提前中止 type={} cursor={}", type, cursor);
                return;
            }
            List<CountRow> rows = posts
                    ? mapper.pagePostCounts(cursor, BATCH)
                    : mapper.pageCommentCounts(cursor, BATCH);
            if (rows.isEmpty()) {
                return;
            }
            cursor = rows.getLast().id();
            state.scanned += rows.size();

            Map<Long, TargetCountView> truth = fetchTruth(type, rows);
            if (truth == null) {
                state.failedBatches++;
                state.consecutiveFailures++;
                if (state.consecutiveFailures >= maxConsecutiveFailures) {
                    state.aborted = true;
                    log.error("对账连续 {} 批拉取真值失败，熔断中止本轮 type={} cursor={}",
                            state.consecutiveFailures, type, cursor);
                    return;
                }
                continue;
            }
            state.consecutiveFailures = 0;

            List<CountRow> changes = new ArrayList<>();
            for (CountRow row : rows) {
                TargetCountView actual = truth.get(row.id());
                long likes = actual == null ? 0 : actual.likeCount();
                long favorites = posts && actual != null ? actual.favoriteCount() : 0;
                if (row.likeCount() != likes || row.favoriteCount() != favorites) {
                    changes.add(new CountRow(row.id(), likes, favorites));
                }
            }
            if (!changes.isEmpty()) {
                state.fixed += tx.execute(status -> applyChanges(posts, changes));
            }
        }
    }

    private static final class RunState {
        int scanned;
        int fixed;
        int failedBatches;
        int consecutiveFailures;
        boolean aborted;
    }

    private int applyChanges(boolean posts, List<CountRow> changes) {
        int updated = 0;
        for (CountRow row : changes) {
            updated += posts
                    ? mapper.overwritePostCounts(row.id(), row.likeCount(), row.favoriteCount())
                    : mapper.overwriteCommentLikeCount(row.id(), row.likeCount());
        }
        return updated;
    }

    private Map<Long, TargetCountView> fetchTruth(String type, List<CountRow> rows) {
        String targets = rows.stream().map(row -> type + ":" + row.id()).collect(Collectors.joining(","));
        Result<List<TargetCountView>> result;
        try {
            result = countClient.counts(targets);
        } catch (Exception e) {
            log.error("对账取真值失败 type={} 批量={}", type, rows.size(), e);
            return null;
        }
        if (result == null || result.data() == null) {
            log.error("对账取真值返回空 body type={}", type);
            return null;
        }
        Map<Long, TargetCountView> byId = new LinkedHashMap<>(result.data().size());
        for (TargetCountView v : result.data()) {
            byId.put(v.targetId(), v);
        }
        return byId;
    }
}
