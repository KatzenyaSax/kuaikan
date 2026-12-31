package top.katzenyasax.kuaikan.ai.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.publisher.Flux;
import top.katzenyasax.kuaikan.ai.config.AiProperties;
import top.katzenyasax.kuaikan.ai.feign.CommunityClient;
import top.katzenyasax.kuaikan.ai.feign.ContentClient;
import top.katzenyasax.kuaikan.ai.llm.LlmChatRequest;
import top.katzenyasax.kuaikan.ai.llm.LlmMessage;
import top.katzenyasax.kuaikan.ai.llm.LlmRouter;
import top.katzenyasax.kuaikan.ai.llm.LlmStreamChunk;
import top.katzenyasax.kuaikan.ai.web.dto.ComposeRequest;
import top.katzenyasax.kuaikan.common.api.Result;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 编辑器内联帮写（P8.2）：无会话持久化，扣减用户日配额，直接流式产出草稿建议。
 */
@Service
public class AiComposeService {

    private static final Logger log = LoggerFactory.getLogger(AiComposeService.class);

    private final AiQuotaService quotaService;
    private final AiProfileService profileService;
    private final LlmRouter llmRouter;
    private final ContentClient contentClient;
    private final CommunityClient communityClient;
    private final AiProperties props;

    public AiComposeService(AiQuotaService quotaService,
                            AiProfileService profileService,
                            LlmRouter llmRouter,
                            ContentClient contentClient,
                            CommunityClient communityClient,
                            AiProperties props) {
        this.quotaService = quotaService;
        this.profileService = profileService;
        this.llmRouter = llmRouter;
        this.contentClient = contentClient;
        this.communityClient = communityClient;
        this.props = props;
    }

    public SseEmitter streamCompose(Long userId, ComposeRequest req, String stubScenario) {
        String lockToken = quotaService.acquireStreamLock(userId);
        AiStream stream = null;
        try {
            quotaService.assertWithinBudget();
            int quotaRemaining = quotaService.consumeQuota(userId);

            // 在创建 SSE 流与启动心跳之前完成档案查询与请求构造
            LlmChatRequest llmReq = buildComposeRequest(userId, req);
            Flux<LlmStreamChunk> chunks = llmRouter.streamChat(llmReq, stubScenario)
                    .timeout(Duration.ofMillis(props.turnTimeoutMs()));

            stream = new AiStream(props.turnTimeoutMs() + 10_000L,
                    () -> quotaService.releaseStreamLock(userId, lockToken));
            stream.send("meta", Map.of("quotaRemaining", quotaRemaining));
            stream.heartbeat();

            return stream.forward(chunks, reply -> {
                quotaService.addBudgetTokens((long) reply.promptTokens() + reply.completionTokens());
            });
        } catch (Throwable t) {
            if (stream != null) {
                stream.cleanup();
            } else {
                quotaService.releaseStreamLock(userId, lockToken);
            }
            throw t;
        }
    }

    private LlmChatRequest buildComposeRequest(Long userId, ComposeRequest req) {
        String draft = req.draft() == null ? "" : req.draft().trim();
        List<LlmMessage> messages = new ArrayList<>(4);
        String instruction = switch (req.mode()) {
            case "EXPAND" -> "你是社区写作助手。请基于用户提供的标题或草稿，扩写为结构清晰、有具体细节的中文 Markdown 正文，只输出可直接填入编辑器的正文内容，不要输出多余客套话。";
            case "POLISH" -> "你是社区写作助手。请润色用户提供的草稿，保持原意、提升表达流畅度与条理性，只输出润色后的内容，不要输出解释。";
            case "SHORTEN" -> "你是社区写作助手。请精简提炼用户提供的草稿，保留核心观点，只输出精简后的内容。";
            case "RECOMMEND_COMMUNITY" -> "你是社区导航助手。根据用户的草稿主题，从提供的站内社群列表里推荐 1~3 个最匹配的社群并简述理由。";
            case "REPLY" -> "你是社区讨论助手。结合提供的原帖内容与用户的思路草稿，起草一条友好、切题的中文评论/回复，只输出回复正文。";
            default -> "请协助优化文本。";
        };
        messages.add(LlmMessage.system(instruction));
        String profileSection = profileService.renderSystemPromptSection(userId);
        if (profileSection != null) {
            messages.add(LlmMessage.system(profileSection));
        }

        if ("RECOMMEND_COMMUNITY".equals(req.mode())) {
            try {
                Result<CommunityClient.CommunityPageRow> res = communityClient.listCommunities(30);
                if (res != null && res.data() != null && res.data().items() != null) {
                    StringBuilder sb = new StringBuilder("站内现有社群：\n");
                    for (CommunityClient.CommunitySummaryRow c : res.data().items()) {
                        sb.append("- ").append(c.name()).append("：")
                                .append(c.description() == null ? "" : c.description()).append("\n");
                    }
                    messages.add(LlmMessage.system(sb.toString()));
                }
            } catch (Exception ignored) {
                // 降级
            }
        }

        if ("REPLY".equals(req.mode()) && req.postId() != null && !req.postId().isBlank()) {
            try {
                Long pid = Long.valueOf(req.postId().trim());
                Result<ContentClient.PostRow> res = contentClient.getPost(pid);
                if (res != null && res.data() != null) {
                    ContentClient.PostRow p = res.data();
                    String body = p.body() == null ? "" : (p.body().length() > 1500 ? p.body().substring(0, 1500) : p.body());
                    messages.add(LlmMessage.system("原帖标题：《" + p.title() + "》\n原帖正文：\n" + body));
                }
            } catch (Exception ignored) {
                // 降级
            }
        }

        messages.add(LlmMessage.user(draft.isEmpty() ? "请帮我起草一段内容。" : draft));
        return new LlmChatRequest(messages, props.maxTokens());
    }
}
