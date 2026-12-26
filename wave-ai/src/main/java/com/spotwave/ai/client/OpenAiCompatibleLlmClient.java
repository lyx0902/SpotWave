package com.spotwave.ai.client;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.spotwave.ai.config.WaveAiProperties;
import com.spotwave.ai.rag.LocalSemanticEmbedder;
import lombok.extern.slf4j.Slf4j;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * OpenAI-compatible HTTP client supporting DeepSeek, Qwen, Gemini, and OpenAI chat completions
 * with native JSON Schema Function Calling and embedding generation (U6).
 */
@Slf4j
public class OpenAiCompatibleLlmClient {

    private final WaveAiProperties properties;
    private final HttpClient httpClient;

    public OpenAiCompatibleLlmClient(WaveAiProperties properties) {
        this.properties = properties;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(Math.max(3, properties.getTimeoutSeconds())))
                .build();
    }

    /**
     * Sends a chat completion request with OpenAI-standard {@code messages} and {@code tools}.
     * Returns the parsed response JSON or {@code null} if no remote API key is configured.
     */
    public JSONObject chatCompletion(List<Map<String, Object>> messages, List<Map<String, Object>> tools) {
        if (!properties.hasRemoteApiKey()) {
            return null;
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", properties.resolveChatModel());
        body.put("messages", messages);
        body.put("temperature", 0.3);
        if (tools != null && !tools.isEmpty()) {
            body.put("tools", tools);
            body.put("tool_choice", "auto");
        }

        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(properties.resolveBaseUrl() + "/chat/completions"))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + properties.getApiKey())
                    .POST(HttpRequest.BodyPublishers.ofString(JSON.toJSONString(body)))
                    .timeout(Duration.ofSeconds(Math.max(5, properties.getTimeoutSeconds())))
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() >= 200 && resp.statusCode() < 300) {
                return JSON.parseObject(resp.body());
            }
            log.warn("OpenAI-compatible chatCompletion failed: provider={}, status={}",
                    properties.getProvider(), resp.statusCode());
            return null;
        } catch (Exception ex) {
            log.warn("OpenAI-compatible chatCompletion unreachable: {}", ex.getMessage());
            return null;
        }
    }

    /**
     * Computes a dense vector via remote {@code /embeddings} when configured, otherwise falls back
     * to {@link LocalSemanticEmbedder}.
     */
    public double[] embed(String text) {
        if (properties.hasRemoteApiKey() && properties.getEmbeddingModel() != null && !properties.getEmbeddingModel().isBlank()) {
            try {
                Map<String, Object> body = Map.of(
                        "model", properties.getEmbeddingModel(),
                        "input", text == null ? "" : text
                );
                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create(properties.resolveBaseUrl() + "/embeddings"))
                        .header("Content-Type", "application/json")
                        .header("Authorization", "Bearer " + properties.getApiKey())
                        .POST(HttpRequest.BodyPublishers.ofString(JSON.toJSONString(body)))
                        .timeout(Duration.ofSeconds(Math.max(5, properties.getTimeoutSeconds())))
                        .build();
                HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
                if (resp.statusCode() >= 200 && resp.statusCode() < 300) {
                    JSONObject parsed = JSON.parseObject(resp.body());
                    JSONArray data = parsed.getJSONArray("data");
                    if (data != null && !data.isEmpty()) {
                        JSONArray arr = data.getJSONObject(0).getJSONArray("embedding");
                        double[] vec = new double[arr.size()];
                        for (int i = 0; i < arr.size(); i++) {
                            vec[i] = arr.getDoubleValue(i);
                        }
                        return vec;
                    }
                }
            } catch (Exception ex) {
                log.debug("Remote embedding unavailable, falling back to local embedder: {}", ex.getMessage());
            }
        }
        return LocalSemanticEmbedder.embed(text);
    }
}
