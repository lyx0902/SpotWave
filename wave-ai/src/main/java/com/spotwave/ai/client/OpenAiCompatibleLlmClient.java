package com.spotwave.ai.client;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.spotwave.ai.config.WaveAiProperties;
import com.spotwave.ai.rag.LocalSemanticEmbedder;
import lombok.extern.slf4j.Slf4j;

import java.io.BufferedReader;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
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

    // Headers may arrive immediately while the SSE body stalls. Bound both phases.
    private static final ScheduledThreadPoolExecutor TIMER = new ScheduledThreadPoolExecutor(1, task -> {
        Thread thread = new Thread(task, "ai-stream-deadline");
        thread.setDaemon(true);
        return thread;
    });
    static {
        TIMER.setRemoveOnCancelPolicy(true);
    }

    public static final class RemoteFailure extends RuntimeException {
        public RemoteFailure(String reason) { super(reason); }
    }

    private Duration remaining(long deadline) {
        long nanos = Math.min(deadline - System.nanoTime(),
                TimeUnit.SECONDS.toNanos(Math.max(1, properties.getTimeoutSeconds())));
        if (nanos <= 0) throw new RemoteFailure("TIMEOUT");
        return Duration.ofNanos(nanos);
    }

    public JSONObject chatCompletion(List<Map<String, Object>> messages, List<Map<String, Object>> tools) {
        try {
            return chatCompletion(messages, tools,
                    System.nanoTime() + TimeUnit.SECONDS.toNanos(Math.max(1, properties.getTimeoutSeconds())), null);
        } catch (RemoteFailure failure) {
            return null;
        }
    }

    public JSONObject chatCompletion(List<Map<String, Object>> messages, List<Map<String, Object>> tools,
                                     long deadline, Consumer<String> delta) {
        if (!properties.hasRemoteApiKey()) return null;
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", properties.resolveChatModel());
        body.put("messages", messages);
        body.put("temperature", 0.3);
        if (delta != null) body.put("stream", true);
        if (tools != null && !tools.isEmpty()) {
            body.put("tools", tools);
            body.put("tool_choice", "auto");
        }
        long end = System.nanoTime() + remaining(deadline).toNanos();
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(properties.resolveBaseUrl() + "/chat/completions"))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + properties.getApiKey())
                    .POST(HttpRequest.BodyPublishers.ofString(JSON.toJSONString(body)))
                    .timeout(remaining(end)).build();
            HttpResponse<InputStream> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream in = resp.body()) {
                int status = resp.statusCode();
                if (status < 200 || status >= 300) {
                    throw new RemoteFailure(switch (status) {
                        case 401, 403 -> "AUTH";
                        case 429 -> "RATE_LIMIT";
                        case 408, 504 -> "TIMEOUT";
                        default -> "UNAVAILABLE";
                    });
                }
                ScheduledFuture<?> timer = TIMER.schedule(() -> {
                    try { in.close(); } catch (IOException ignored) { }
                }, remaining(end).toNanos(), TimeUnit.NANOSECONDS);
                try {
                    if (delta != null && resp.headers().firstValue("Content-Type").orElse("")
                            .toLowerCase(java.util.Locale.ROOT).contains("text/event-stream")) {
                        return readStream(in, delta);
                    }
                    return JSON.parseObject(in.readAllBytes());
                } finally {
                    timer.cancel(false);
                }
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new RemoteFailure("UNAVAILABLE");
        } catch (HttpTimeoutException ex) {
            throw new RemoteFailure("TIMEOUT");
        } catch (com.alibaba.fastjson2.JSONException | IllegalArgumentException ex) {
            throw new RemoteFailure("INVALID_RESPONSE");
        } catch (IOException ex) {
            throw new RemoteFailure(System.nanoTime() >= end ? "TIMEOUT" : "UNAVAILABLE");
        }
    }

    private JSONObject readStream(InputStream in, Consumer<String> delta) throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        StringBuilder text = new StringBuilder();
        String reportedModel = null;
        Map<Integer, JSONObject> calls = new java.util.TreeMap<>();
        for (String line; (line = reader.readLine()) != null;) {
            if (!line.startsWith("data:")) continue;
            String data = line.substring(5).trim();
            if (data.isEmpty()) continue;
            if ("[DONE]".equals(data)) {
                JSONObject message = JSONObject.of("role", "assistant", "content", text.toString());
                if (!calls.isEmpty()) message.put("tool_calls", new JSONArray(calls.values()));
                return JSONObject.of("model", reportedModel, "choices", JSONArray.of(JSONObject.of("message", message)));
            }
            JSONObject chunk = JSON.parseObject(data);
            if (chunk == null || chunk.containsKey("error")) throw new RemoteFailure("UNAVAILABLE");
            if (chunk.get("model") instanceof String name && !name.isBlank()) reportedModel = name;
            JSONArray choices = chunk.getJSONArray("choices");
            if (choices == null || choices.isEmpty()) continue;
            JSONObject choice = choices.getJSONObject(0);
            if (choice == null) throw new RemoteFailure("INVALID_RESPONSE");
            JSONObject part = choice.getJSONObject("delta");
            if (part == null) continue;
            String content = part.getString("content");
            if (content != null && !content.isEmpty()) {
                text.append(content);
                delta.accept(content);
            }
            JSONArray fragments = part.getJSONArray("tool_calls");
            if (fragments == null) continue;
            for (int i = 0; i < fragments.size(); i++) {
                JSONObject fragment = fragments.getJSONObject(i);
                if (fragment == null) throw new RemoteFailure("INVALID_RESPONSE");
                JSONObject call = calls.computeIfAbsent(fragment.getIntValue("index"), ignored ->
                        JSONObject.of("type", "function", "function", JSONObject.of("arguments", "")));
                if (fragment.containsKey("id") && fragment.getString("id") != null) call.put("id", fragment.getString("id"));
                JSONObject fn = fragment.getJSONObject("function");
                if (fn == null) continue;
                JSONObject target = call.getJSONObject("function");
                for (String key : List.of("name", "arguments")) {
                    if (fn.getString(key) != null) target.put(key, target.getOrDefault(key, "") + fn.getString(key));
                }
            }
        }
        throw new EOFException("Incomplete model stream");
    }

    /**
     * Computes a dense vector via remote {@code /embeddings} when configured, otherwise falls back
     * to {@link LocalSemanticEmbedder}.
     */
    public double[] embed(String text) {
        return embed(text, System.nanoTime() + TimeUnit.SECONDS.toNanos(Math.max(1, properties.getTimeoutSeconds())));
    }

    public double[] embed(String text, long deadline) {
        if (deadline - System.nanoTime() <= 0) return LocalSemanticEmbedder.embed(text);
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
                        .timeout(remaining(deadline))
                        .build();
                var pending = httpClient.sendAsync(req, HttpResponse.BodyHandlers.ofString());
                HttpResponse<String> resp;
                try {
                    resp = pending.get(req.timeout().orElseThrow().toNanos(), TimeUnit.NANOSECONDS);
                } finally {
                    pending.cancel(true);
                }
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
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                log.debug("Remote embedding interrupted, falling back to local embedder");
            } catch (Exception ex) {
                log.debug("Remote embedding unavailable, falling back to local embedder: {}", ex.getMessage());
            }
        }
        return LocalSemanticEmbedder.embed(text);
    }
}
