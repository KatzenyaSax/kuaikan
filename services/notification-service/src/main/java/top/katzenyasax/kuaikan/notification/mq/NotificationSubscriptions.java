package top.katzenyasax.kuaikan.notification.mq;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import top.katzenyasax.kuaikan.common.mq.RocketSubscription;
import top.katzenyasax.kuaikan.common.mq.Topics;
import top.katzenyasax.kuaikan.notification.service.MessageService;

@Configuration(proxyBeanMethods = false)
public class NotificationSubscriptions {

    private final String namesrv;
    private final MessageService messages;

    public NotificationSubscriptions(@Value("${kuaikan.mq.namesrv-addr:127.0.0.1:9876}") String namesrv,
                                     MessageService messages) {
        this.namesrv = namesrv;
        this.messages = messages;
    }

    @Bean
    RocketSubscription interactionNotifications(@Value("${kuaikan.notify.interaction-consumer-group}") String group) {
        return new RocketSubscription(namesrv, group, Topics.INTERACTION_CHANGED, messages::onInteractionChanged);
    }

    @Bean
    RocketSubscription commentNotifications(@Value("${kuaikan.notify.comment-consumer-group}") String group) {
        return new RocketSubscription(namesrv, group, Topics.COMMENT_CREATED, messages::onCommentCreated);
    }

    @Bean
    RocketSubscription followNotifications(@Value("${kuaikan.notify.follow-consumer-group}") String group) {
        return new RocketSubscription(namesrv, group, Topics.USER_FOLLOWED, messages::onUserFollowed);
    }

    @Bean
    RocketSubscription banNotifications(@Value("${kuaikan.notify.banned-consumer-group}") String group) {
        return new RocketSubscription(namesrv, group, Topics.USER_BANNED, messages::onUserBanned);
    }
}
