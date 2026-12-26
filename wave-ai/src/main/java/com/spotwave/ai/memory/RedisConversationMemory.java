package com.spotwave.ai.memory;

import com.spotwave.ai.config.WaveAiProperties;
import com.spotwave.ai.model.AiChatMessage;
import com.spotwave.redis.core.RedisCache;
import com.spotwave.redis.core.RedisKeyBuild;
import com.spotwave.redis.core.RedisKeyManage;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Redis-backed multi-turn AI conversation memory with sliding window eviction (U6).
 */
public class RedisConversationMemory {

    private final RedisCache redisCache;
    private final WaveAiProperties properties;
    private final Map<String, List<AiChatMessage>> localFallback = new ConcurrentHashMap<>();

    public RedisConversationMemory(RedisCache redisCache, WaveAiProperties properties) {
        this.redisCache = redisCache;
        this.properties = properties;
    }

    public List<AiChatMessage> getHistory(String userKey, String sessionId) {
        RedisKeyBuild key = RedisKeyBuild.createRedisKey(RedisKeyManage.AI_CONVERSATION_MEMORY, userKey, sessionId);
        if (redisCache != null) {
            try {
                List<AiChatMessage> cached = redisCache.getJsonList(key, AiChatMessage.class);
                if (cached != null) {
                    return new ArrayList<>(cached);
                }
            } catch (Exception ignored) {
                // Fallback to local map when Redis is unavailable
            }
        }
        return new ArrayList<>(localFallback.getOrDefault(key.getRelKey(), List.of()));
    }

    public void appendTurn(String userKey, String sessionId, String userText, String assistantText) {
        List<AiChatMessage> history = getHistory(userKey, sessionId);
        long now = System.currentTimeMillis();
        history.add(AiChatMessage.builder().role("user").content(userText).timestamp(now).build());
        history.add(AiChatMessage.builder().role("assistant").content(assistantText).timestamp(now + 1).build());

        int maxMessages = Math.max(2, properties.getMaxHistoryRounds() * 2);
        if (history.size() > maxMessages) {
            history = new ArrayList<>(history.subList(history.size() - maxMessages, history.size()));
        }

        RedisKeyBuild key = RedisKeyBuild.createRedisKey(RedisKeyManage.AI_CONVERSATION_MEMORY, userKey, sessionId);
        if (redisCache != null) {
            try {
                redisCache.setJson(key, history, Math.max(5L, properties.getMemoryTtlMinutes()), TimeUnit.MINUTES);
                return;
            } catch (Exception ignored) {
                // Fallback to local store
            }
        }
        localFallback.put(key.getRelKey(), history);
    }

    public void clear(String userKey, String sessionId) {
        RedisKeyBuild key = RedisKeyBuild.createRedisKey(RedisKeyManage.AI_CONVERSATION_MEMORY, userKey, sessionId);
        localFallback.remove(key.getRelKey());
        if (redisCache != null) {
            try {
                redisCache.delete(key);
            } catch (Exception ignored) {
                // Ignore cleanup failure
            }
        }
    }
}
