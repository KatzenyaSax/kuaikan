package top.katzenyasax.kuaikan.common.outbox;

import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.client.producer.SendStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** 轮询到期事件。收到 SEND_OK 后批量标记，标记前中断可能导致重复投递。 */
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private static final int MAX_PURGE_BATCHES = 20;

    private final OutboxMapper outboxMapper;
    private final OutboxProducer producer;
    private final OutboxProperties properties;

    // 仅由同一个 fixedDelay 任务读写，连续空轮询依次等待 1、2、3 秒。
    private long nextPollAtMs;
    private long idleDelayMs;
    private int lastPurgeHour = -1;

    public OutboxRelay(OutboxMapper outboxMapper, OutboxProducer producer, OutboxProperties properties) {
        this.outboxMapper = outboxMapper;
        this.producer = producer;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${kuaikan.outbox.relay-interval:1s}")
    public void relay() {
        long nowMs = System.currentTimeMillis();
        if (nowMs < nextPollAtMs) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        List<OutboxEvent> pending = outboxMapper.pickPending(now, properties.getBatchSize());
        if (pending.isEmpty()) {
            idleDelayMs = Math.min(idleDelayMs + 1000, 3000);
            nextPollAtMs = nowMs + idleDelayMs;
            purgeOncePerHour(now);
            return;
        }
        idleDelayMs = 0;
        nextPollAtMs = 0;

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
            // 只有部分派生计数能由对账修复，其他事件需人工处理。
            outboxMapper.markAbandoned(row.getId());
            log.error("outbox 超过重试上限，放弃 eventId={} topic={} reason={}",
                    row.getEventId(), row.getTopic(), reason);
            return;
        }
        long backoff = 1L << Math.min(next, 8); // 2、4、8 秒递增，最长 256 秒。
        outboxMapper.scheduleRetry(row.getId(), LocalDateTime.now().plusSeconds(backoff));
        log.warn("outbox 投递失败，{} 秒后重试（第 {} 次）eventId={} reason={}",
                backoff, next, row.getEventId(), reason);
    }
}
