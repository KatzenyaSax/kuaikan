package top.katzenyasax.kuaikan.common.outbox;

import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;

/** 启用方在本库创建 t_outbox 并扫描 OutboxMapper。调度随开关一起开启。 */
@AutoConfiguration
@EnableScheduling
@ConditionalOnClass({DefaultMQProducer.class, com.baomidou.mybatisplus.core.mapper.BaseMapper.class})
@ConditionalOnProperty(prefix = "kuaikan.outbox", name = "enabled", havingValue = "true")
@EnableConfigurationProperties(OutboxProperties.class)
public class OutboxAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public OutboxProducer outboxProducer(
            OutboxProperties properties,
            @Value("${spring.application.name:service}") String applicationName,
            // MQ 地址统一从 kuaikan.mq.namesrv-addr 取，与消费端同一个来源
            @Value("${kuaikan.mq.namesrv-addr:127.0.0.1:9876}") String namesrvAddr) {
        return new OutboxProducer(
                applicationName, namesrvAddr, properties.getProducerGroup());
    }

    @Bean
    @ConditionalOnMissingBean
    public OutboxRelay outboxRelay(OutboxMapper outboxMapper,
                                   OutboxProducer producer,
                                   OutboxProperties properties) {
        return new OutboxRelay(outboxMapper, producer, properties);
    }
}
