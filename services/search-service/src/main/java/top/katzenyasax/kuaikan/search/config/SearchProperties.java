package top.katzenyasax.kuaikan.search.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

@ConfigurationProperties(prefix = "kuaikan.search")
public record SearchProperties(
        @DefaultValue("http://127.0.0.1:9200") String elasticsearchUri,
        @DefaultValue("3s") Duration connectTimeout,
        @DefaultValue("10s") Duration readTimeout,
        @DefaultValue("200") int rebuildPageSize,
        @DefaultValue("500") int bulkSize,
        @DefaultValue Embedding embedding,
        @DefaultValue Rerank rerank) {

    public record Embedding(
            @DefaultValue("http://127.0.0.1:8089") String baseUrl,
            @DefaultValue("BAAI/bge-small-zh-v1.5") String model,
            @DefaultValue("") String apiKey,
            @DefaultValue("3s") Duration connectTimeout,
            @DefaultValue("15s") Duration readTimeout,
            @DefaultValue("16") int batchSize,
            @DefaultValue("60") int rrfK,
            @DefaultValue("0.78") double relatedMinScore) {

        @Override
        public String toString() {
            return "Embedding[model=" + model + "]";
        }
    }

    public record Rerank(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("http://127.0.0.1:8090") String baseUrl,
            @DefaultValue("2s") Duration connectTimeout,
            @DefaultValue("8s") Duration readTimeout,
            @DefaultValue("8") int candidateLimit,
            @DefaultValue("0.0") double minScore) {}
}
