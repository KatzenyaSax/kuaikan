package top.katzenyasax.kuaikan.search.mq;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import top.katzenyasax.kuaikan.common.mq.NoteChanged;
import top.katzenyasax.kuaikan.common.mq.PostCreated;
import top.katzenyasax.kuaikan.common.mq.PostDeleted;
import top.katzenyasax.kuaikan.common.mq.RocketSubscription;
import top.katzenyasax.kuaikan.common.mq.Topics;
import top.katzenyasax.kuaikan.common.mq.UserProfileUpdated;
import top.katzenyasax.kuaikan.search.service.DirectoryService;
import top.katzenyasax.kuaikan.search.service.PostIndexService;
import top.katzenyasax.kuaikan.search.service.VectorIndexService;

/** 关键词和向量索引各用独立的消费组，向量服务故障时不阻塞关键词检索。 */
@Configuration(proxyBeanMethods = false)
public class SearchSubscriptions {

    private final String namesrv;
    private final ObjectMapper json;

    public SearchSubscriptions(@Value("${kuaikan.mq.namesrv-addr:127.0.0.1:9876}") String namesrv,
                               ObjectMapper json) {
        this.namesrv = namesrv;
        this.json = json;
    }

    @Bean
    RocketSubscription postCreated(@Value("${kuaikan.search.post-created-consumer-group}") String group,
                                   PostIndexService posts) {
        return new RocketSubscription(namesrv, group, Topics.POST_CREATED, payload -> {
            posts.indexPost(json.readValue(payload, PostCreated.class));
            return true;
        });
    }

    @Bean
    RocketSubscription postDeleted(@Value("${kuaikan.search.post-deleted-consumer-group}") String group,
                                   PostIndexService posts) {
        return new RocketSubscription(namesrv, group, Topics.POST_DELETED, payload -> {
            posts.deletePost(json.readValue(payload, PostDeleted.class).postId());
            return true;
        });
    }

    @Bean
    RocketSubscription postVectorCreated(@Value("${kuaikan.search.post-vector-created-consumer-group}") String group,
                                         VectorIndexService vectors) {
        return new RocketSubscription(namesrv, group, Topics.POST_CREATED, payload -> {
            vectors.indexPostChunks(json.readValue(payload, PostCreated.class));
            return true;
        });
    }

    @Bean
    RocketSubscription postVectorDeleted(@Value("${kuaikan.search.post-vector-deleted-consumer-group}") String group,
                                         VectorIndexService vectors) {
        return new RocketSubscription(namesrv, group, Topics.POST_DELETED, payload -> {
            vectors.deletePostChunks(json.readValue(payload, PostDeleted.class).postId());
            return true;
        });
    }

    @Bean
    RocketSubscription noteVectorChanged(@Value("${kuaikan.search.note-vector-changed-consumer-group}") String group,
                                         VectorIndexService vectors) {
        return new RocketSubscription(namesrv, group, Topics.NOTE_CHANGED, payload -> {
            vectors.syncNoteChunks(json.readValue(payload, NoteChanged.class).noteId());
            return true;
        });
    }

    @Bean
    RocketSubscription profileUpdated(@Value("${kuaikan.search.user-updated-consumer-group}") String group,
                                      DirectoryService directory, PostIndexService posts) {
        return new RocketSubscription(namesrv, group, Topics.USER_PROFILE_UPDATED, payload -> {
            UserProfileUpdated event = json.readValue(payload, UserProfileUpdated.class);
            if (event.userId() != null) {
                try {
                    directory.evictNickname(Long.valueOf(event.userId()));
                } catch (NumberFormatException ignored) {
                    // 非数字 ID 没有对应的本地缓存项，仍要更新索引。
                }
            }
            posts.updateAuthorNickname(event.userId(), event.nickname());
            return true;
        });
    }
}
