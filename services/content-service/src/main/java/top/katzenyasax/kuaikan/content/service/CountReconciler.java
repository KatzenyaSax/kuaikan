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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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

    /** 每 10 分钟一次。P7 换 XXL-Job（多实例、可观测） */
    @Scheduled(fixedDelayString = "${kuaikan.reconcile.interval:10m}")
    public void scheduled() {
        try {
            reconcileAll();
        } catch (Exception e) {
            log.error("定时对账失败", e);
        }
    }

    /**
     * 全量对账：只对与真值有偏差的行执行 UPDATE（稳态零写库），单批次共事务提交。
     */
    public Map<String, Object> reconcileAll() {
        long start = System.currentTimeMillis();
        int fixed = 0;

        long cursor = 0;
        while (true) {
            List<CountReconcileMapper.PostCountRow> rows = mapper.pagePostCounts(cursor, BATCH);
            if (rows.isEmpty()) {
                break;
            }
            fixed += reconcilePostsBatch(rows);
            cursor = rows.get(rows.size() - 1).id();
        }

        cursor = 0;
        while (true) {
            List<CountReconcileMapper.CommentCountRow> rows = mapper.pageCommentCounts(cursor, BATCH);
            if (rows.isEmpty()) {
                break;
            }
            fixed += reconcileCommentsBatch(rows);
            cursor = rows.get(rows.size() - 1).id();
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("fixed", fixed);
        result.put("elapsedMs", (int) (System.currentTimeMillis() - start));
        log.info("对账完成 {}", result);
        return result;
    }

    private int reconcilePostsBatch(List<CountReconcileMapper.PostCountRow> rows) {
        List<Long> ids = rows.stream().map(CountReconcileMapper.PostCountRow::id).toList();
        Map<Long, TargetCountView> truth = fetchTruth("post", ids);
        if (truth == null) {
            return 0;
        }
        List<long[]> diffs = new ArrayList<>();
        for (CountReconcileMapper.PostCountRow r : rows) {
            TargetCountView v = truth.get(r.id());
            long like = v == null ? 0 : v.likeCount();
            long fav = v == null ? 0 : v.favoriteCount();
            if (r.likeCount() != like || r.favoriteCount() != fav) {
                diffs.add(new long[]{r.id(), like, fav});
            }
        }
        if (diffs.isEmpty()) {
            return 0;
        }
        Integer updated = tx.execute(status -> {
            int count = 0;
            for (long[] d : diffs) {
                count += mapper.overwritePostCounts(d[0], d[1], d[2]);
            }
            return count;
        });
        return updated == null ? 0 : updated;
    }

    private int reconcileCommentsBatch(List<CountReconcileMapper.CommentCountRow> rows) {
        List<Long> ids = rows.stream().map(CountReconcileMapper.CommentCountRow::id).toList();
        Map<Long, TargetCountView> truth = fetchTruth("comment", ids);
        if (truth == null) {
            return 0;
        }
        List<long[]> diffs = new ArrayList<>();
        for (CountReconcileMapper.CommentCountRow r : rows) {
            TargetCountView v = truth.get(r.id());
            long like = v == null ? 0 : v.likeCount();
            if (r.likeCount() != like) {
                diffs.add(new long[]{r.id(), like});
            }
        }
        if (diffs.isEmpty()) {
            return 0;
        }
        Integer updated = tx.execute(status -> {
            int count = 0;
            for (long[] d : diffs) {
                count += mapper.overwriteCommentLikeCount(d[0], d[1]);
            }
            return count;
        });
        return updated == null ? 0 : updated;
    }

    private Map<Long, TargetCountView> fetchTruth(String type, List<Long> ids) {
        StringBuilder sb = new StringBuilder(ids.size() * 26);
        for (Long id : ids) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(type).append(':').append(id);
        }
        Result<List<TargetCountView>> result;
        try {
            result = countClient.counts(sb.toString());
        } catch (Exception e) {
            log.error("对账取真值失败 type={} 批量={}", type, ids.size(), e);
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
