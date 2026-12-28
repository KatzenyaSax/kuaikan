package top.katzenyasax.kuaikan.content.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import top.katzenyasax.kuaikan.common.api.Result;
import top.katzenyasax.kuaikan.content.feign.InteractionCountClient;
import top.katzenyasax.kuaikan.content.feign.TargetCountView;
import top.katzenyasax.kuaikan.content.mapper.CountReconcileMapper;
import top.katzenyasax.kuaikan.content.mapper.CountReconcileMapper.CountRow;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class CountReconciler {

    private static final Logger log = LoggerFactory.getLogger(CountReconciler.class);

    private static final int BATCH = 200;

    private final CountReconcileMapper mapper;
    private final InteractionCountClient countClient;
    private final TransactionTemplate tx;

    public CountReconciler(CountReconcileMapper mapper,
                           InteractionCountClient countClient,
                           TransactionTemplate tx) {
        this.mapper = mapper;
        this.countClient = countClient;
        this.tx = tx;
    }

    @Scheduled(fixedDelayString = "${kuaikan.reconcile.interval:10m}")
    public void scheduled() {
        try {
            reconcileAll();
        } catch (Exception e) {
            log.error("定时对账失败", e);
        }
    }

    /** 按 ID 分页读内容库，向互动服务批量查询事实计数。每批只写回有差异的行。 */
    public Map<String, Object> reconcileAll() {
        long start = System.currentTimeMillis();
        int fixed = reconcile("post") + reconcile("comment");

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("fixed", fixed);
        result.put("elapsedMs", (int) (System.currentTimeMillis() - start));
        log.info("对账完成 {}", result);
        return result;
    }

    private int reconcile(String type) {
        boolean posts = type.equals("post");
        long cursor = 0;
        int fixed = 0;
        while (true) {
            List<CountRow> rows = posts
                    ? mapper.pagePostCounts(cursor, BATCH)
                    : mapper.pageCommentCounts(cursor, BATCH);
            if (rows.isEmpty()) {
                return fixed;
            }
            cursor = rows.getLast().id();

            Map<Long, TargetCountView> truth = fetchTruth(type, rows);
            if (truth == null) {
                continue; // 上游不可用时跳过整批，等下一轮再对账。
            }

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
                fixed += tx.execute(status -> applyChanges(posts, changes));
            }
        }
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
