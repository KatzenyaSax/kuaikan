package top.katzenyasax.kuaikan.common.outbox;

import jakarta.annotation.PreDestroy;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.client.producer.SendStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;

/**
 * 轮询到期事件并投递到 RocketMQ，同时以独立定时任务清理过期已投递记录。
 * 收到 SEND_OK 后批量标记；标记前进程中断可能导致重复投递，消费端须保证幂等。
 */
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private static final int PURGE_SQL_BATCH_SIZE = 1000;

    private final OutboxMapper outboxMapper;
    private final OutboxProducer producer;
    private final OutboxProperties properties;
    private final ExecutorService sendExecutor = Executors.newVirtualThreadPerTaskExecutor();

    // 仅由同一个 fixedDelay relay 任务读写，连续空轮询依次等待 1、2、3 秒。
    private long nextPollAtMs;
    private long idleDelayMs;

    public OutboxRelay(OutboxMapper outboxMapper, OutboxProducer producer, OutboxProperties properties) {
        this.outboxMapper = outboxMapper;
        this.producer = producer;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${kuaikan.outbox.relay-interval:1s}")
    public void relay() {
        if (!producer.isReady()) {
            return;
        }
        long nowMs = System.currentTimeMillis();
        if (nowMs < nextPollAtMs) {
            return;
        }

        int batchSize = Math.max(1, properties.getBatchSize());
        int maxBatches = Math.max(1, properties.getMaxBatchesPerRun());

        for (int batch = 0; batch < maxBatches; batch++) {
            if (Thread.currentThread().isInterrupted() || !producer.isReady()) {
                return;
            }
            List<OutboxEvent> pending = outboxMapper.pickPending(LocalDateTime.now(), batchSize);
            if (pending.isEmpty()) {
                if (batch == 0) {
                    idleDelayMs = Math.min(idleDelayMs + 1000, 3000);
                    nextPollAtMs = System.currentTimeMillis() + idleDelayMs;
                }
                return;
            }
            idleDelayMs = 0;
            nextPollAtMs = 0;

            int sentCount = dispatchBatch(pending);
            // 本批未取满（队列已排空）或整批全失败（如 Broker 不可用）时结束本轮，避免空转。
            if (pending.size() < batchSize || sentCount == 0) {
                return;
            }
        }
    }

    /** 独立于发送路径的历史清理任务，不依赖空闲轮询或整点第 0 分钟。 */
    @Scheduled(
            fixedDelayString = "${kuaikan.outbox.purge-interval:10m}",
            initialDelayString = "${kuaikan.outbox.purge-initial-delay:1m}"
    )
    public void purgeDelivered() {
        int maxBatches = Math.max(1, properties.getPurgeMaxBatches());
        long pauseMs = Math.max(0L, properties.getPurgeBatchPauseMs());
        LocalDateTime before = LocalDateTime.now().minus(properties.getKeepDelivered());
        int totalPurged = 0;
        int batches = 0;
        try {
            for (int i = 0; i < maxBatches; i++) {
                if (Thread.currentThread().isInterrupted()) {
                    break;
                }
                int purged = outboxMapper.purgeDelivered(before);
                totalPurged += purged;
                batches++;
                if (purged < PURGE_SQL_BATCH_SIZE) {
                    break;
                }
                if (pauseMs > 0 && i + 1 < maxBatches) {
                    Thread.sleep(pauseMs);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("outbox 历史清理被中断，本次已清理 {} 条", totalPurged);
            return;
        } catch (Exception e) {
            log.error("outbox 历史清理失败，本次已清理 {} 条", totalPurged, e);
            return;
        }
        if (totalPurged > 0) {
            log.info("已清理 {} 条已投递的 outbox 记录（{} 批）", totalPurged, batches);
        }
    }

    @PreDestroy
    public void close() {
        sendExecutor.shutdown();
    }

    private int dispatchBatch(List<OutboxEvent> pending) {
        int concurrency = Math.max(1, properties.getSendConcurrency());
        List<SendOutcome> outcomes = (pending.size() == 1 || concurrency == 1)
                ? sendSequentially(pending)
                : sendConcurrently(pending, concurrency);

        List<Long> sentIds = new ArrayList<>(outcomes.size());
        for (SendOutcome outcome : outcomes) {
            if (outcome.status() == OutcomeStatus.SENT) {
                sentIds.add(outcome.event().getId());
            } else if (outcome.status() == OutcomeStatus.FAILED) {
                retryOrAbandon(outcome.event(), outcome.errorReason());
            }
        }
        if (!sentIds.isEmpty()) {
            outboxMapper.markSentBatch(sentIds);
        }
        return sentIds.size();
    }

    private List<SendOutcome> sendSequentially(List<OutboxEvent> pending) {
        List<SendOutcome> outcomes = new ArrayList<>(pending.size());
        for (OutboxEvent row : pending) {
            if (Thread.currentThread().isInterrupted()) {
                break;
            }
            outcomes.add(sendOne(row));
        }
        return outcomes;
    }

    private List<SendOutcome> sendConcurrently(List<OutboxEvent> pending, int concurrency) {
        Semaphore permits = new Semaphore(concurrency);
        List<Future<SendOutcome>> futures = new ArrayList<>(pending.size());
        for (OutboxEvent row : pending) {
            try {
                futures.add(sendExecutor.submit(() -> {
                    try {
                        permits.acquire();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return SendOutcome.skipped(row);
                    }
                    try {
                        return sendOne(row);
                    } finally {
                        permits.release();
                    }
                }));
            } catch (RejectedExecutionException e) {
                // 容器停机导致执行器关闭，保留未发送行待重启后再投
                break;
            }
        }

        List<SendOutcome> outcomes = new ArrayList<>(futures.size());
        boolean interrupted = false;
        for (Future<SendOutcome> future : futures) {
            if (interrupted) {
                future.cancel(true);
                continue;
            }
            try {
                outcomes.add(future.get());
            } catch (InterruptedException e) {
                interrupted = true;
                Thread.currentThread().interrupt();
                future.cancel(true);
            } catch (ExecutionException e) {
                log.error("outbox 并发投递出现未预期异常", e.getCause());
            }
        }
        return outcomes;
    }

    private SendOutcome sendOne(OutboxEvent row) {
        try {
            SendResult result = producer.send(row.getTopic(), row.getEventId(), row.getPayload());
            if (result != null && result.getSendStatus() == SendStatus.SEND_OK) {
                return SendOutcome.sent(row);
            }
            return SendOutcome.failed(row,
                    "sendStatus=" + (result == null ? "null" : result.getSendStatus()));
        } catch (Exception e) {
            return SendOutcome.failed(row, e.toString());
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

    private enum OutcomeStatus { SENT, FAILED, SKIPPED }

    private record SendOutcome(OutboxEvent event, OutcomeStatus status, String errorReason) {
        static SendOutcome sent(OutboxEvent event) {
            return new SendOutcome(event, OutcomeStatus.SENT, null);
        }

        static SendOutcome failed(OutboxEvent event, String reason) {
            return new SendOutcome(event, OutcomeStatus.FAILED, reason);
        }

        static SendOutcome skipped(OutboxEvent event) {
            return new SendOutcome(event, OutcomeStatus.SKIPPED, null);
        }
    }
}
