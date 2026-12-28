package top.katzenyasax.kuaikan.content.mq;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import top.katzenyasax.kuaikan.common.mq.RocketSubscription;
import top.katzenyasax.kuaikan.common.mq.Topics;
import top.katzenyasax.kuaikan.content.service.InteractionEventConsumer;

@Configuration(proxyBeanMethods = false)
public class ContentSubscriptions {

    @Bean
    RocketSubscription interactionCounts(@Value("${kuaikan.mq.namesrv-addr:127.0.0.1:9876}") String namesrv,
                                         InteractionEventConsumer handler) {
        return new RocketSubscription(namesrv, "kuaikan-content-interaction-consumer",
                Topics.INTERACTION_CHANGED, handler::handle);
    }
}
