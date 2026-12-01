package top.katzenyasax.kuaikan.common.outbox;

import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.client.producer.SendStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * outbox 轮询投递。
 *
 * 空闲时自适应退避（最长 3 秒），有待发消息时立刻恢复高频并批量标记已投递，
 * 既大幅削减空闲 MySQL 轮询 QPS，又保证投递延迟远低于 5 秒 SLA。
 */
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    /** 退避上限：5 分钟，避免无限增长 */
    private static final long MAX_BACKOFF_SECONDS = 300;
    /** 空闲退避上限（毫秒）：3 秒，兼顾闲时减负与 5 秒内投递 SLA */
    private static final long IDLE_BACKOFF_MAX_MS = 3000;
    /** 每次清理最多执行批数 */
    private static final int MAX_PURGE_BATCHES = 20;

    private final OutboxMapper outboxMapper;
    private final OutboxProducer producer;
    private final OutboxProperties properties;
    private final AtomicLong nextIdlePollAtMs = new AtomicLong(0L);
    private final AtomicInteger idleStreak = new AtomicInteger(0);
    private volatile int lastPurgeHour = -1;

    public OutboxRelay(OutboxMapper outboxMapper, OutboxProducer producer, OutboxProperties properties) {
        this.outboxMapper = outboxMapper;
        this.producer = producer;
        this.properties = properties;
    }

    /** 业务提交后可主动唤醒，立即重设空闲退避 */
    public void wakeUp() {
        idleStreak.set(0);
        nextIdlePollAtMs.set(0L);
    }

    @Scheduled(fixedDelayString = "${kuaikan.outbox.relay-interval:1s}")
    public void relay() {
        long nowMs = System.currentTimeMillis();
        if (nowMs < nextIdlePollAtMs.get()) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        List<OutboxEvent> pending = outboxMapper.pickPending(now, properties.getBatchSize());
        if (pending.isEmpty()) {
            int streak = Math.min(idleStreak.incrementAndGet(), 4);
            long delayMs = Math.min(1000L * (1L << (streak - 1)), IDLE_BACKOFF_MAX_MS);
            nextIdlePollAtMs.set(nowMs + delayMs);
            purgeOncePerHour(now);
            return;
        }
        idleStreak.set(0);
        nextIdlePollAtMs.set(0L);

        List<Long> sentIds = new ArrayList<>(pending.size());
        for (OutboxEvent row : pending) {
            try {
                SendResult result = producer.send(row.getTopic(), row.getEventId(), row.getPayload());
                if (result != null && result.getSendStatus() == SendStatus.SEND_OK) {
                    sentIds.add(row.getId());
                } else {
                    retryOrAbandon(row, "sendStatus=" + (result == null ? "null" : result.getSendStatus()));
                }
            } catch (Exception e) {
                retryOrAbandon(row, e.toString());
            }
        }
        if (!sentIds.isEmpty()) {
            outboxMapper.markSentBatch(sentIds);
        }
    }

    private void purgeOncePerHour(LocalDateTime now) {
        int hourKey = now.getDayOfYear() * 24 + now.getHour();
        if (now.getMinute() != 0 || hourKey == lastPurgeHour) {
            return;
        }
        lastPurgeHour = hourKey;
        LocalDateTime before = now.minus(properties.getKeepDelivered());
        int totalPurged = 0;
        for (int i = 0; i < MAX_PURGE_BATCHES; i++) {
            int purged = outboxMapper.purgeDelivered(before);
            totalPurged += purged;
            if (purged < 1000) {
                break;
            }
        }
        if (totalPurged > 0) {
            log.info("已清理 {} 条已投递的 outbox 记录", totalPurged);
        }
    }

    private void retryOrAbandon(OutboxEvent row, String reason) {
        int next = (row.getRetryCount() == null ? 0 : row.getRetryCount()) + 1;
        if (next > properties.getMaxRetry()) {
            // 放弃后事件就真丢了 —— 这正是对账不是可选项的原因（ADR 0010）。
            // 消息类事件的"对账"是人工重放：outbox 表必须可人工重放，这是它的主要价值。
            outboxMapper.markAbandoned(row.getId());
            log.error("outbox 超过重试上限，放弃 eventId={} topic={} reason={}",
                    row.getEventId(), row.getTopic(), reason);
            return;
        }
        long backoff = Math.min((1L << Math.min(next, 8)), MAX_BACKOFF_SECONDS);
        outboxMapper.scheduleRetry(row.getId(), LocalDateTime.now().plusSeconds(backoff));
        log.warn("outbox 投递失败，{} 秒后重试（第 {} 次）eventId={} reason={}",
                backoff, next, row.getEventId(), reason);
    }
}
