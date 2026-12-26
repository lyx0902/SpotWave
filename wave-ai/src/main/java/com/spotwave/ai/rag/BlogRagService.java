package com.spotwave.ai.rag;

import com.alibaba.fastjson2.JSON;
import com.spotwave.ai.client.OpenAiCompatibleLlmClient;
import com.spotwave.ai.model.BlogVectorDocument;
import com.spotwave.ai.spi.SpotWaveAiDataProvider;
import com.spotwave.redis.core.RedisCache;
import com.spotwave.redis.core.RedisKeyBuild;
import com.spotwave.redis.core.RedisKeyManage;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Discovery blog RAG vector index and semantic retrieval engine (U6).
 * Persists vectorized blog documents in Redis ({@code spotwave:ai:rag:blogs}) and ranks semantic hits
 * with budget constraints (e.g. "人均150以内") and shop jump links.
 */
@Slf4j
public class BlogRagService {

    private static final Pattern BUDGET_PATTERN = Pattern.compile("(?:人均|预算|低于|以内|不超过)\\s*(\\d{2,4})|(\\d{2,4})\\s*(?:元|块)?(?:以内|以下)");

    private final OpenAiCompatibleLlmClient llmClient;
    private final SpotWaveAiDataProvider dataProvider;
    private final RedisCache redisCache;
    private final Map<Long, BlogVectorDocument> vectorStore = new ConcurrentHashMap<>();

    public BlogRagService(OpenAiCompatibleLlmClient llmClient,
                          SpotWaveAiDataProvider dataProvider,
                          RedisCache redisCache) {
        this.llmClient = llmClient;
        this.dataProvider = dataProvider;
        this.redisCache = redisCache;
    }

    public int reindexAllQualityBlogs() {
        if (dataProvider == null) {
            return 0;
        }
        List<BlogVectorDocument> docs = dataProvider.loadQualityBlogsForRag();
        if (docs == null || docs.isEmpty()) {
            return 0;
        }
        RedisKeyBuild ragKey = RedisKeyBuild.createRedisKey(RedisKeyManage.AI_RAG_BLOG_VECTORS);
        int indexed = 0;
        for (BlogVectorDocument doc : docs) {
            String corpus = buildCorpus(doc);
            doc.setEmbedding(llmClient.embed(corpus));
            vectorStore.put(doc.getBlogId(), doc);
            if (redisCache != null) {
                redisCache.hPut(ragKey, String.valueOf(doc.getBlogId()), JSON.toJSONString(doc));
            }
            indexed++;
        }
        log.info("SpotWave BlogRagService indexed {} discovery blogs into vector store", indexed);
        return indexed;
    }

    public void indexSingleDocument(BlogVectorDocument doc) {
        if (doc == null || doc.getBlogId() == null) {
            return;
        }
        doc.setEmbedding(llmClient.embed(buildCorpus(doc)));
        vectorStore.put(doc.getBlogId(), doc);
        if (redisCache != null) {
            redisCache.hPut(RedisKeyBuild.createRedisKey(RedisKeyManage.AI_RAG_BLOG_VECTORS),
                    String.valueOf(doc.getBlogId()), JSON.toJSONString(doc));
        }
    }

    public List<BlogVectorDocument> searchSemantic(String query, int topK) {
        if (vectorStore.isEmpty()) {
            loadFromRedisOrReindex();
        }
        if (vectorStore.isEmpty()) {
            return List.of();
        }
        Long maxPriceFen = extractMaxBudgetFen(query);
        double[] queryVec = llmClient.embed(query);

        record ScoredDoc(BlogVectorDocument doc, double score) {
        }
        List<ScoredDoc> scored = new ArrayList<>();
        for (BlogVectorDocument doc : vectorStore.values()) {
            if (maxPriceFen != null && doc.getAvgPrice() != null && doc.getAvgPrice() > maxPriceFen) {
                continue;
            }
            double sim = LocalSemanticEmbedder.cosineSimilarity(queryVec, doc.getEmbedding());
            double qualityBonus = ((doc.getScore() == null ? 45 : doc.getScore()) / 50.0) * 0.15
                    + Math.min(0.15, Math.log1p(doc.getLiked() == null ? 0 : doc.getLiked()) * 0.03);
            scored.add(new ScoredDoc(doc, sim + qualityBonus));
        }
        scored.sort(Comparator.comparingDouble(ScoredDoc::score).reversed());

        int limit = Math.max(1, topK);
        return scored.stream().limit(limit).map(ScoredDoc::doc).toList();
    }

    public static Long extractMaxBudgetFen(String query) {
        if (query == null || query.isBlank()) {
            return null;
        }
        Matcher m = BUDGET_PATTERN.matcher(query);
        if (m.find()) {
            String num = m.group(1) != null ? m.group(1) : m.group(2);
            if (num != null) {
                return Long.parseLong(num) * 100L;
            }
        }
        return null;
    }

    private void loadFromRedisOrReindex() {
        if (redisCache != null) {
            try {
                Map<Object, Object> entries = redisCache.hEntries(
                        RedisKeyBuild.createRedisKey(RedisKeyManage.AI_RAG_BLOG_VECTORS));
                if (entries != null && !entries.isEmpty()) {
                    for (Object raw : entries.values()) {
                        BlogVectorDocument doc = JSON.parseObject(String.valueOf(raw), BlogVectorDocument.class);
                        if (doc != null && doc.getBlogId() != null) {
                            vectorStore.put(doc.getBlogId(), doc);
                        }
                    }
                    return;
                }
            } catch (Exception ex) {
                log.debug("Redis RAG load skipped: {}", ex.getMessage());
            }
        }
        reindexAllQualityBlogs();
    }

    private String buildCorpus(BlogVectorDocument doc) {
        return String.join(" ",
                safe(doc.getTitle()),
                safe(doc.getShopName()),
                safe(doc.getArea()),
                safe(doc.getContent())
        );
    }

    private String safe(String s) {
        return s == null ? "" : s;
    }
}
