package top.katzenyasax.kuaikan.common.mq;

import jakarta.annotation.PreDestroy;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.client.consumer.listener.MessageListenerConcurrently;
import org.apache.rocketmq.common.consumer.ConsumeFromWhere;
import org.apache.rocketmq.common.message.MessageExt;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** 一个订阅对应一个独立消费组。业务处理返回 false 或抛出异常时由 MQ 重投。 */
public final class RocketSubscription {

    @FunctionalInterface
    public interface Handler {
        boolean handle(String payload) throws Exception;
    }

    private static final Logger log = LoggerFactory.getLogger(RocketSubscription.class);

    private final String namesrv;
    private final String group;
    private final String topic;
    private final Handler handler;
    private final ScheduledExecutorService retry;
    private DefaultMQPushConsumer consumer;

    public RocketSubscription(String namesrv, String group, String topic, Handler handler) {
        this.namesrv = namesrv;
        this.group = group;
        this.topic = topic;
        this.handler = handler;
        this.retry = Executors.newSingleThreadScheduledExecutor(
                Thread.ofPlatform().daemon().name(group + "-retry").factory());
    }

    @EventListener(ApplicationReadyEvent.class)
    public synchronized void start() {
        if (consumer != null || retry.isShutdown()) {
            return;
        }
        try {
            DefaultMQPushConsumer client = new DefaultMQPushConsumer(group);
            client.setNamesrvAddr(namesrv);
            client.setConsumeFromWhere(ConsumeFromWhere.CONSUME_FROM_FIRST_OFFSET);
            client.subscribe(topic, "*");
            client.registerMessageListener((MessageListenerConcurrently) (batch, ctx) -> consume(batch));
            client.start();
            consumer = client;
            log.info("消费者已启动 topic={} group={}", topic, group);
        } catch (Exception e) {
            log.warn("消费者启动失败，30 秒后重试 topic={} group={}", topic, group, e);
            retry.schedule(this::start, 30, TimeUnit.SECONDS);
        }
    }

    private ConsumeConcurrentlyStatus consume(List<MessageExt> messages) {
        for (MessageExt message : messages) {
            try {
                if (!handler.handle(new String(message.getBody(), StandardCharsets.UTF_8))) {
                    return ConsumeConcurrentlyStatus.RECONSUME_LATER;
                }
            } catch (Exception e) {
                log.error("消费失败，将重投 topic={} group={} msgId={} reconsumeTimes={}",
                        topic, group, message.getMsgId(), message.getReconsumeTimes(), e);
                return ConsumeConcurrentlyStatus.RECONSUME_LATER;
            }
        }
        return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
    }

    @PreDestroy
    public synchronized void stop() {
        retry.shutdownNow();
        if (consumer != null) {
            consumer.shutdown();
        }
    }
}
