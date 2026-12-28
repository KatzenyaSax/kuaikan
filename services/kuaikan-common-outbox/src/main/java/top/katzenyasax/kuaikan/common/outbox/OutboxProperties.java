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
}
