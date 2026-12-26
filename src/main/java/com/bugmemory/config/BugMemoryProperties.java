package com.bugmemory.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

@ConfigurationProperties(prefix = "bugmemory")
public record BugMemoryProperties(
        GitHubProperties github,
        SearchProperties search,
        AiProperties ai,
        SecurityProperties security
) {
    public record GitHubProperties(
            String baseUrl,
            List<String> allowedHosts,
            String token,
            String webhookSecret,
            int maxPagesPerRun,
            int maxBodyChars,
            int maxDiffChars
    ) {
    }

    public record SearchProperties(
            int topK,
            int rrfK,
            double minRrfScore,
            double signatureWeight,
            double keywordWeight,
            double vectorWeight,
            double maxFeedbackBoost,
            boolean rerankerEnabled
    ) {
        @ConstructorBinding
        public SearchProperties {
        }

        public SearchProperties(
                int topK,
                int rrfK,
                double minRrfScore,
                double signatureWeight,
                double keywordWeight,
                double vectorWeight,
                double maxFeedbackBoost
        ) {
            this(topK, rrfK, minRrfScore, signatureWeight, keywordWeight, vectorWeight, maxFeedbackBoost, false);
        }
    }

    public record AiProperties(
            int dailyTokenQuota,
            int maxPromptTokens,
            int maxOutputTokens,
            int embeddingDimensions
    ) {
    }

    public record SecurityProperties(
            String tokenMasterKey,
            String adminUsername,
            String adminPassword,
            String apiKey,
            int rateLimitPerMinute,
            int maxStackTraceChars,
            boolean rlsEnabled
    ) {
    }
}
