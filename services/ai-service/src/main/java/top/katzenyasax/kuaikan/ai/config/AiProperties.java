package top.katzenyasax.kuaikan.ai.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "kuaikan.ai")
public record AiProperties(
        @DefaultValue("https://api.deepseek.com/v1") String baseUrl,
        @DefaultValue("deepseek-chat") String model,
        @DefaultValue("") String apiKey,
        @DefaultValue("true") boolean stubEnabled,
        @DefaultValue("5000") long connectTimeoutMs,
        @DefaultValue("20000") long firstTokenTimeoutMs,
        @DefaultValue("90000") long turnTimeoutMs,
        @DefaultValue("2048") int maxTokens,
        @DefaultValue("50") int dailyQuota,
        @DefaultValue("5000000") long dailyTokenBudget,
        @DefaultValue("5") int maxToolSteps,
        @DefaultValue("10") int historyTurns,
        @DefaultValue("30") int actionTtlMinutes,
        @DefaultValue("24") int summaryCacheHours,
        @DefaultValue("30") int retentionDays) {

    @Override
    public String toString() {
        return "AiProperties[model=" + model + ", stubEnabled=" + stubEnabled + "]";
    }
}
