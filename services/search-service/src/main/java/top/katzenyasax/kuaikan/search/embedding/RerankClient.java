package top.katzenyasax.kuaikan.search.embedding;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import top.katzenyasax.kuaikan.search.config.SearchProperties;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 本机 TEI Cross-Encoder {@code /rerank} 客户端。
 *
 * <p>基于与 {@link EmbeddingClient} 一致的 UTF-8 {@code byte[]} 编解码通道，
 * 避免 Spring 默认 ISO-8859-1 损坏中文文本。
 */
@Component
public class RerankClient {

    public record ScoredIndex(int index, double score) {
    }

    private final RestClient rest;
    private final ObjectMapper json;
    private final SearchProperties.Rerank config;

    public RerankClient(ObjectMapper json, SearchProperties props) {
        this.json = json;
        this.config = props.getRerank();
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(config.getConnectTimeout())
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(config.getReadTimeout());
        String baseUrl = config.getBaseUrl() == null ? "" : config.getBaseUrl().replaceAll("/+$", "");
        this.rest = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .build();
    }

    public boolean isEnabled() {
        return config.isEnabled() && config.getBaseUrl() != null && !config.getBaseUrl().isBlank();
    }

    /** 调用 TEI /rerank 对候选文本打分并按精排分降序返回 */
    public List<ScoredIndex> rerank(String query, List<String> texts) {
        if (!isEnabled() || texts == null || texts.isEmpty()) {
            return List.of();
        }
        Map<String, Object> body = new LinkedHashMap<>(3);
        body.put("query", query == null ? "" : query);
        body.put("texts", texts);
        body.put("truncate", true);
        String payload = write(body);

        String response;
        try {
            byte[] raw = rest.post()
                    .uri("/rerank")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload.getBytes(StandardCharsets.UTF_8))
                    .retrieve()
                    .body(byte[].class);
            response = raw == null ? "[]" : new String(raw, StandardCharsets.UTF_8);
        } catch (RestClientResponseException e) {
            throw new IllegalStateException("Rerank 请求失败：HTTP " + e.getStatusCode().value()
                    + " " + e.getResponseBodyAsString(), e);
        }

        JsonNode root = readTree(response);
        if (!root.isArray()) {
            throw new IllegalStateException("Rerank 返回格式异常：expected array");
        }

        List<ScoredIndex> items = new ArrayList<>(root.size());
        for (JsonNode node : root) {
            int idx = node.path("index").asInt(-1);
            if (idx < 0 || idx >= texts.size()) {
                continue;
            }
            double score = node.path("score").asDouble(0.0);
            items.add(new ScoredIndex(idx, score));
        }
        items.sort(Comparator.comparingDouble(ScoredIndex::score).reversed());
        return items;
    }

    private String write(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("序列化 Rerank 请求失败", e);
        }
    }

    private JsonNode readTree(String body) {
        try {
            return json.readTree(body);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("解析 Rerank 响应失败", e);
        }
    }
}
