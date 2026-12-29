package top.katzenyasax.kuaikan.common.outbox;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "kuaikan.outbox")
public class OutboxProperties {

    private boolean enabled;

    /** 每轮最多取多少条 */
    private int batchSize = 100;

    /** 超出重试上限时标记为已放弃（status=2），保留原事件。 */
    private int maxRetry = 20;

    /** 为空时使用应用名加 -outbox-producer。 */
    private String producerGroup = "";

    /** 已投递的行保留多久后清理，否则表会无限增长 */
    private Duration keepDelivered = Duration.ofDays(7);

    /** 单批内并发发往 RocketMQ 的最大在途数（1 表示串行） */
    private int sendConcurrency = 16;

    /** 满批时单轮 relay 最多连续拉取多少批，避免积压时每批硬等 relay-interval */
    private int maxBatchesPerRun = 20;

    /** 单轮历史清理最多执行多少批（每批 LIMIT 1000） */
    private int purgeMaxBatches = 50;

    /** 历史清理连续分批删除之间的短暂间隔（毫秒），降低主库抖动 */
    private long purgeBatchPauseMs = 20;

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public int getBatchSize() { return batchSize; }
    public void setBatchSize(int batchSize) { this.batchSize = batchSize; }
    public int getMaxRetry() { return maxRetry; }
    public void setMaxRetry(int maxRetry) { this.maxRetry = maxRetry; }
    public String getProducerGroup() { return producerGroup; }
    public void setProducerGroup(String producerGroup) { this.producerGroup = producerGroup; }
    public Duration getKeepDelivered() { return keepDelivered; }
    public void setKeepDelivered(Duration keepDelivered) { this.keepDelivered = keepDelivered; }
    public int getSendConcurrency() { return sendConcurrency; }
    public void setSendConcurrency(int sendConcurrency) { this.sendConcurrency = sendConcurrency; }
    public int getMaxBatchesPerRun() { return maxBatchesPerRun; }
    public void setMaxBatchesPerRun(int maxBatchesPerRun) { this.maxBatchesPerRun = maxBatchesPerRun; }
    public int getPurgeMaxBatches() { return purgeMaxBatches; }
    public void setPurgeMaxBatches(int purgeMaxBatches) { this.purgeMaxBatches = purgeMaxBatches; }
    public long getPurgeBatchPauseMs() { return purgeBatchPauseMs; }
    public void setPurgeBatchPauseMs(long purgeBatchPauseMs) { this.purgeBatchPauseMs = purgeBatchPauseMs; }
}
