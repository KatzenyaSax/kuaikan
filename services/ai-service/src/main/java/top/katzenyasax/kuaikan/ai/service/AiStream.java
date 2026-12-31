package top.katzenyasax.kuaikan.ai.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.Disposable;
import reactor.core.Disposables;
import reactor.core.publisher.Flux;
import top.katzenyasax.kuaikan.ai.llm.LlmStreamChunk;
import top.katzenyasax.kuaikan.common.error.AiErrorCode;
import top.katzenyasax.kuaikan.common.error.BizException;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;

/** 一次 SSE 响应拥有心跳、模型订阅和用户流锁，任一关闭路径都只释放一次。 */
final class AiStream {
    private static final Logger log = LoggerFactory.getLogger(AiStream.class);

    private final SseEmitter emitter;
    private final Runnable releaseLock;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final ReentrantLock sendLock = new ReentrantLock();
    private final Disposable.Composite subscriptions = Disposables.composite();

    AiStream(long timeoutMs, Runnable releaseLock) {
        this.emitter = new SseEmitter(timeoutMs);
        this.releaseLock = releaseLock;
        emitter.onCompletion(this::cleanup);
        emitter.onError(error -> cleanup());
        emitter.onTimeout(this::complete);
    }

    SseEmitter emitter() {
        return emitter;
    }

    boolean isClosed() {
        return closed.get();
    }

    void meta(Long conversationId, Long messageId, int quotaRemaining) {
        send("meta", Map.of(
                "conversationId", String.valueOf(conversationId),
                "messageId", String.valueOf(messageId),
                "quotaRemaining", quotaRemaining));
    }

    void heartbeat() {
        track(Flux.interval(Duration.ofSeconds(15)).subscribe(tick -> send(SseEmitter.event().comment("ping"))));
    }

    void track(Disposable sub) {
        // 同步完成或客户端提前断开时，Composite 会立即取消迟到的订阅。
        subscriptions.add(sub);
    }

    void send(String name, Object data) {
        send(SseEmitter.event().name(name).data(data));
    }

    private void send(SseEmitter.SseEventBuilder event) {
        sendLock.lock();
        try {
            if (!isClosed()) emitter.send(event);
        } catch (Exception e) {
            log.debug("SSE 写入失败", e);
            cleanup();
        } finally {
            sendLock.unlock();
        }
    }

    record Reply(String text, int promptTokens, int completionTokens) {}

    /** 帮写和确认卡回复都只有一轮文本输出，完成后的持久化与计费交给调用方。 */
    SseEmitter forward(Flux<LlmStreamChunk> chunks, Consumer<Reply> onReply) {
        StringBuilder text = new StringBuilder();
        AtomicInteger prompt = new AtomicInteger();
        AtomicInteger completion = new AtomicInteger();
        track(chunks.subscribe(chunk -> {
            if (isClosed()) return;
            if (chunk.promptTokens() != null) prompt.set(chunk.promptTokens());
            if (chunk.completionTokens() != null) completion.set(chunk.completionTokens());
            if (chunk.contentDelta() != null && !chunk.contentDelta().isEmpty()) {
                text.append(chunk.contentDelta());
                send("delta", Map.of("text", chunk.contentDelta()));
            }
        }, this::error, () -> {
            if (isClosed()) return;
            try {
                onReply.accept(new Reply(text.toString(), prompt.get(), completion.get()));
                done(prompt.get(), completion.get());
            } catch (Throwable t) {
                error(t);
            }
        }));
        return emitter;
    }

    void done(int prompt, int completion) {
        send("done", Map.of("usage", Map.of("promptTokens", prompt, "completionTokens", completion)));
        complete();
    }

    void error(Throwable error) {
        if (isClosed()) return;
        int code = AiErrorCode.AI_UNAVAILABLE.code();
        String message = AiErrorCode.AI_UNAVAILABLE.message();
        if (error instanceof BizException be) {
            code = be.code();
            message = be.getMessage();
        }
        log.warn("AI 流式响应失败 code={}", code, error);
        send("error", Map.of("code", code, "message", message));
        complete();
    }

    private void complete() {
        cleanup();
        try {
            emitter.complete();
        } catch (IllegalStateException ignored) {
            // 客户端已经断开。
        }
    }

    void cleanup() {
        if (closed.compareAndSet(false, true)) {
            subscriptions.dispose();
            try {
                releaseLock.run();
            } catch (Exception e) {
                log.warn("释放 AI 流锁失败", e);
            }
        }
    }
}
