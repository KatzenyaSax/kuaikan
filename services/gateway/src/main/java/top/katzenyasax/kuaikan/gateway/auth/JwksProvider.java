package top.katzenyasax.kuaikan.gateway.auth;

import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 按 kid 缓存预构建的 {@link RSASSAVerifier}，避免每请求重复构造 JCA PublicKey，
 * 并通过 single-flight 与未知 kid 冷却时间防止 JWKS 放大风暴。
 */
@Component
public class JwksProvider {

    private static final Logger log = LoggerFactory.getLogger(JwksProvider.class);
    private static final long REFRESH_COOLDOWN_NANOS = Duration.ofSeconds(5).toNanos();

    private final WebClient webClient;
    private final String jwksUri;
    private volatile Map<String, RSASSAVerifier> verifierCache = Map.of();
    private volatile long lastRefreshNanos = 0L;
    private final AtomicReference<Mono<Map<String, RSASSAVerifier>>> inFlightRefresh = new AtomicReference<>();

    public JwksProvider(WebClient.Builder builder,
                        @Value("${kuaikan.auth.jwks-uri:http://user-service:8081/internal/jwks}") String jwksUri) {
        this.webClient = builder.build();
        this.jwksUri = jwksUri;
    }

    /**
     * 取 kid 对应的验签器。缓存未命中时走 single-flight 刷新（带 5s 冷却防未知 kid 洪水）。
     */
    public Mono<RSASSAVerifier> verifierFor(String kid) {
        if (kid == null || kid.isBlank()) {
            return Mono.empty();
        }
        RSASSAVerifier cached = verifierCache.get(kid);
        if (cached != null) {
            return Mono.just(cached);
        }
        long now = System.nanoTime();
        long prev = lastRefreshNanos;
        if (prev != 0L && now - prev < REFRESH_COOLDOWN_NANOS && !verifierCache.isEmpty()) {
            return Mono.empty();
        }
        return refresh().flatMap(loaded -> {
            RSASSAVerifier v = loaded.get(kid);
            return v == null ? Mono.empty() : Mono.just(v);
        });
    }

    private Mono<Map<String, RSASSAVerifier>> refresh() {
        Mono<Map<String, RSASSAVerifier>> existing = inFlightRefresh.get();
        if (existing != null) {
            return existing;
        }
        Mono<Map<String, RSASSAVerifier>> fresh = webClient.get()
                .uri(jwksUri)
                .retrieve()
                .bodyToMono(String.class)
                .timeout(Duration.ofSeconds(3))
                .map(body -> {
                    try {
                        JWKSet set = JWKSet.parse(body);
                        Map<String, RSASSAVerifier> loaded = new HashMap<>();
                        for (JWK jwk : set.getKeys()) {
                            if (jwk instanceof RSAKey rsaKey && rsaKey.getKeyID() != null) {
                                loaded.put(rsaKey.getKeyID(), new RSASSAVerifier(rsaKey));
                            }
                        }
                        if (loaded.isEmpty()) {
                            throw new IllegalStateException("JWKS 里没有可用的 RSA 公钥");
                        }
                        Map<String, RSASSAVerifier> snapshot = Map.copyOf(loaded);
                        this.verifierCache = snapshot;
                        this.lastRefreshNanos = System.nanoTime();
                        log.info("已刷新 JWKS kids={}", snapshot.keySet());
                        return snapshot;
                    } catch (Exception e) {
                        throw new IllegalStateException("解析 JWKS 失败: " + e.getMessage(), e);
                    }
                })
                .doFinally(sig -> inFlightRefresh.set(null))
                .cache();

        if (inFlightRefresh.compareAndSet(null, fresh)) {
            return fresh;
        }
        Mono<Map<String, RSASSAVerifier>> winner = inFlightRefresh.get();
        return winner != null ? winner : fresh;
    }
}
