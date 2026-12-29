package com.spotwave.core.search;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;

/**
 * Lightweight zero-conflict Elasticsearch 8 REST client using JDK 17 HttpClient + Fastjson2 (U5).
 * Supports optional Basic/ApiKey auth, item-level bulk error checking, and clean index deletion.
 */
@Slf4j
@Component
public class ElasticsearchRestClient {

    private final SearchProperties properties;
    private final HttpClient httpClient;

    public ElasticsearchRestClient(SearchProperties properties) {
        this.properties = properties;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(Math.max(2, properties.getTimeoutSeconds())))
                .build();
    }

    public boolean deleteIndex(String indexName) {
        try {
            HttpRequest req = requestBuilder(baseUri() + "/" + indexName)
                    .DELETE()
                    .timeout(Duration.ofSeconds(properties.getTimeoutSeconds()))
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() == 200 || resp.statusCode() == 404) {
                return true;
            }
            log.warn("Elasticsearch deleteIndex returned HTTP {} for [{}]: {}", resp.statusCode(), indexName, resp.body());
            return false;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception ex) {
            log.warn("Elasticsearch deleteIndex failed for [{}]: {}", indexName, ex.getMessage());
            return false;
        }
    }

    public boolean ensureIndex(String indexName, String mappingJson) {
        try {
            HttpRequest headReq = requestBuilder(baseUri() + "/" + indexName)
                    .method("HEAD", HttpRequest.BodyPublishers.noBody())
                    .timeout(Duration.ofSeconds(properties.getTimeoutSeconds()))
                    .build();
            HttpResponse<Void> headResp = httpClient.send(headReq, HttpResponse.BodyHandlers.discarding());
            if (headResp.statusCode() == 200) {
                return true;
            }
            HttpRequest createReq = requestBuilder(baseUri() + "/" + indexName)
                    .header("Content-Type", "application/json")
                    .PUT(HttpRequest.BodyPublishers.ofString(mappingJson))
                    .timeout(Duration.ofSeconds(properties.getTimeoutSeconds()))
                    .build();
            HttpResponse<String> createResp = httpClient.send(createReq, HttpResponse.BodyHandlers.ofString());
            boolean ok = createResp.statusCode() >= 200 && createResp.statusCode() < 300;
            if (!ok) {
                log.warn("Elasticsearch create index [{}] returned HTTP {}: {}", indexName, createResp.statusCode(), createResp.body());
            }
            return ok;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception ex) {
            log.warn("Elasticsearch ensureIndex failed for [{}]: {}", indexName, ex.getMessage());
            return false;
        }
    }

    public boolean upsertDocument(String indexName, String docId, Map<String, Object> document) {
        try {
            HttpRequest req = requestBuilder(baseUri() + "/" + indexName + "/_doc/" + docId)
                    .header("Content-Type", "application/json")
                    .PUT(HttpRequest.BodyPublishers.ofString(JSON.toJSONString(document)))
                    .timeout(Duration.ofSeconds(properties.getTimeoutSeconds()))
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            boolean ok = resp.statusCode() >= 200 && resp.statusCode() < 300;
            if (!ok) {
                log.warn("Elasticsearch upsert {}/{} returned HTTP {}: {}", indexName, docId, resp.statusCode(), resp.body());
            }
            return ok;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception ex) {
            log.warn("Elasticsearch upsert failed for {}/{}: {}", indexName, docId, ex.getMessage());
            return false;
        }
    }

    public boolean deleteDocument(String indexName, String docId) {
        try {
            HttpRequest req = requestBuilder(baseUri() + "/" + indexName + "/_doc/" + docId)
                    .DELETE()
                    .timeout(Duration.ofSeconds(properties.getTimeoutSeconds()))
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            boolean ok = resp.statusCode() == 200 || resp.statusCode() == 404;
            if (!ok) {
                log.warn("Elasticsearch delete {}/{} returned HTTP {}: {}", indexName, docId, resp.statusCode(), resp.body());
            }
            return ok;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception ex) {
            log.warn("Elasticsearch delete failed for {}/{}: {}", indexName, docId, ex.getMessage());
            return false;
        }
    }

    public boolean bulkUpsert(String indexName, Map<String, Map<String, Object>> docsById) {
        if (docsById == null || docsById.isEmpty()) {
            return true;
        }
        StringBuilder ndjson = new StringBuilder();
        for (Map.Entry<String, Map<String, Object>> entry : docsById.entrySet()) {
            ndjson.append("{\"index\":{\"_index\":\"").append(indexName)
                    .append("\",\"_id\":\"").append(entry.getKey()).append("\"}}\n");
            ndjson.append(JSON.toJSONString(entry.getValue())).append("\n");
        }
        try {
            HttpRequest req = requestBuilder(baseUri() + "/_bulk?refresh=true")
                    .header("Content-Type", "application/x-ndjson")
                    .POST(HttpRequest.BodyPublishers.ofString(ndjson.toString()))
                    .timeout(Duration.ofSeconds(Math.max(10, properties.getTimeoutSeconds() * 2)))
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            return isBulkResponseSuccessful(indexName, resp.statusCode(), resp.body());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception ex) {
            log.warn("Elasticsearch bulkUpsert failed for [{}]: {}", indexName, ex.getMessage());
            return false;
        }
    }

    public static boolean isBulkResponseSuccessful(String indexName, int statusCode, String responseBody) {
        if (statusCode < 200 || statusCode >= 300) {
            log.warn("Elasticsearch bulkUpsert returned HTTP {} for [{}]: {}", statusCode, indexName, responseBody);
            return false;
        }
        if (responseBody == null || responseBody.isBlank()) {
            return true;
        }
        JSONObject parsed = JSON.parseObject(responseBody);
        if (parsed != null && Boolean.TRUE.equals(parsed.getBoolean("errors"))) {
            log.error("Elasticsearch bulkUpsert reported item-level errors for [{}]: {}", indexName, responseBody);
            return false;
        }
        return true;
    }

    public JSONObject search(String indexName, String dslJson) {
        try {
            HttpRequest req = requestBuilder(baseUri() + "/" + indexName + "/_search")
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(dslJson))
                    .timeout(Duration.ofSeconds(properties.getTimeoutSeconds()))
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() >= 200 && resp.statusCode() < 300) {
                return JSON.parseObject(resp.body());
            }
            log.warn("Elasticsearch search returned HTTP {} for [{}]: {}", resp.statusCode(), indexName, resp.body());
            return null;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception ex) {
            log.warn("Elasticsearch search unavailable for [{}], degrading to fallback: {}", indexName, ex.getMessage());
            return null;
        }
    }

    private HttpRequest.Builder requestBuilder(String uri) {
        HttpRequest.Builder builder = HttpRequest.newBuilder().uri(URI.create(uri));
        if (properties.getApiKey() != null && !properties.getApiKey().isBlank()) {
            builder.header("Authorization", "ApiKey " + properties.getApiKey().trim());
        } else if (properties.getUsername() != null && !properties.getUsername().isBlank()) {
            String raw = properties.getUsername().trim() + ":" + (properties.getPassword() == null ? "" : properties.getPassword());
            String encoded = Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
            builder.header("Authorization", "Basic " + encoded);
        }
        return builder;
    }

    private String baseUri() {
        String uri = properties.getUri() == null ? "http://127.0.0.1:9200" : properties.getUri();
        return uri.endsWith("/") ? uri.substring(0, uri.length() - 1) : uri;
    }
}
