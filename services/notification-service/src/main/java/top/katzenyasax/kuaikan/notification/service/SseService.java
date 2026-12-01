package top.katzenyasax.kuaikan.notification.service;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

@Service
public class SseService {

    private static final Logger log = LoggerFactory.getLogger(SseService.class);

    /** 30 分钟。客户端断开后由浏览器自动重连，服务端不需要长时间挂着一个死连接 */
    private static final long EMITTER_TIMEOUT_MS = 30 * 60 * 1000L;

    /** 心跳间隔。必须小于网关与 nginx 的读超时（都是 3600s，这里留足余量） */
    private static final long HEARTBEAT_MS = 15_000L;

    private final Map<Long, Set<SseEmitter>> emitters = new ConcurrentHashMap<>();
    private final ScheduledExecutorService expiryScheduler =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "sse-token-expiry");
                t.setDaemon(true);
                return t;
            });

    @PreDestroy
    public void shutdown() {
        expiryScheduler.shutdownNow();
    }

    /**
     * 建立连接。
     *
     * @param tokenExpEpochSecond 由网关注入的 {@code X-Token-Exp}；null 表示不确定
     */
    public SseEmitter subscribe(Long userId, Long tokenExpEpochSecond) {
        SseEmitter emitter = new SseEmitter(EMITTER_TIMEOUT_MS);
        emitters.computeIfAbsent(userId, k -> new CopyOnWriteArraySet<>()).add(emitter);

        AtomicReference<ScheduledFuture<?>> expiryFutureRef = new AtomicReference<>();
        Runnable cleanup = () -> {
            ScheduledFuture<?> future = expiryFutureRef.getAndSet(null);
            if (future != null) {
                future.cancel(false);
            }
            removeEmitter(userId, emitter);
        };
        emitter.onCompletion(cleanup);
        emitter.onTimeout(cleanup);
        emitter.onError(e -> cleanup.run());

        try {
            emitter.send(SseEmitter.event().name("connected").data(String.valueOf(userId)));
        } catch (IOException e) {
            cleanup.run();
            throw new IllegalStateException("SSE 首帧发送失败", e);
        }

        scheduleTokenExpiry(userId, emitter, tokenExpEpochSecond, cleanup, expiryFutureRef);
        log.info("SSE 已连接 userId={} 当前连接数={}", userId, emitters.getOrDefault(userId, Set.of()).size());
        return emitter;
    }

    private void removeEmitter(Long userId, SseEmitter emitter) {
        emitters.computeIfPresent(userId, (k, set) -> {
            set.remove(emitter);
            return set.isEmpty() ? null : set;
        });
    }

    /**
     * token 到点主动断流（复用单线程 ScheduledExecutorService，断开时立即 cancel，零线程泄漏）。
     */
    private void scheduleTokenExpiry(Long userId, SseEmitter emitter,
                                     Long tokenExpEpochSecond, Runnable cleanup,
                                     AtomicReference<ScheduledFuture<?>> expiryFutureRef) {
        if (tokenExpEpochSecond == null) {
            return;
        }
        long delayMs = tokenExpEpochSecond * 1000L - System.currentTimeMillis();
        if (delayMs <= 0) {
            expire(emitter, cleanup);
            return;
        }
        ScheduledFuture<?> future = expiryScheduler.schedule(() -> {
            try {
                expire(emitter, cleanup);
            } catch (Exception e) {
                log.debug("SSE token 断流任务异常 userId={} {}", userId, e.toString());
            }
        }, delayMs, TimeUnit.MILLISECONDS);
        expiryFutureRef.set(future);
    }

    private void expire(SseEmitter emitter, Runnable cleanup) {
        try {
            emitter.send(SseEmitter.event().name("expired").data("token"));
        } catch (Exception ignored) {
            // 对端已经走了，正常
        }
        try {
            emitter.complete();
        } catch (Exception ignored) {
            // 同上
        }
        cleanup.run();
    }

    /**
     * 心跳。
     *
     * 注释帧（`: ping`）不触发 EventSource 的 message 事件，
     * 但能让 TCP 连接保持活跃，避免中间设备把空闲连接掐掉。
     */
    @Scheduled(fixedRate = HEARTBEAT_MS)
    public void heartbeat() {
        emitters.forEach((userId, set) -> {
            for (SseEmitter emitter : set) {
                try {
                    emitter.send(SseEmitter.event().comment("ping"));
                } catch (Exception e) {
                    removeEmitter(userId, emitter);
                }
            }
        });
    }

    public void pushNewMessage(Long userId, String messageId, String type) {
        Set<SseEmitter> set = emitters.get(userId);
        if (set == null || set.isEmpty()) {
            return;
        }
        for (SseEmitter emitter : set) {
            try {
                emitter.send(SseEmitter.event()
                        .name("message")
                        .data(Map.of("id", messageId, "type", type)));
            } catch (Exception e) {
                removeEmitter(userId, emitter);
            }
        }
    }
}
