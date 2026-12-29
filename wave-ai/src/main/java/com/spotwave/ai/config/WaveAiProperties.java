package com.spotwave.ai.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Multi-provider OpenAI-compatible AI configuration supporting DeepSeek, Qwen, Gemini, and OpenAI (U6).
 */
@Data
@ConfigurationProperties(prefix = "spotwave.ai")
public class WaveAiProperties {

    private boolean enabled = true;

    /**
     * Provider preset: deepseek, qwen, gemini, openai.
     */
    private String provider = "deepseek";

    /**
     * Optional explicit OpenAI-compatible base URL overriding provider preset.
     */
    private String baseUrl = "";

    private String apiKey = "";

    private String chatModel = "";

    private String embeddingModel = "";

    private int maxHistoryRounds = 6;
    private long memoryTtlMinutes = 120L;
    private int userRateLimitPerMinute = 20;
    private int ragTopK = 4;
    private int timeoutSeconds = 20;
    private int totalTimeoutSeconds = 50;

    public String resolveBaseUrl() {
        if (baseUrl != null && !baseUrl.isBlank()) {
            return baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        }
        String p = provider == null ? "deepseek" : provider.trim().toLowerCase();
        return switch (p) {
            case "qwen" -> "https://dashscope.aliyuncs.com/compatible-mode/v1";
            case "gemini" -> "https://generativelanguage.googleapis.com/v1beta/openai";
            case "openai" -> "https://api.openai.com/v1";
            default -> "https://api.deepseek.com/v1";
        };
    }

    public String resolveChatModel() {
        if (chatModel != null && !chatModel.isBlank()) {
            return chatModel;
        }
        String p = provider == null ? "deepseek" : provider.trim().toLowerCase();
        return switch (p) {
            case "qwen" -> "qwen-plus";
            case "gemini" -> "gemini-2.5-flash";
            case "openai" -> "gpt-4o-mini";
            default -> "deepseek-chat";
        };
    }

    public boolean hasRemoteApiKey() {
        return apiKey != null && !apiKey.isBlank();
    }
}
