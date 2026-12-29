package com.spotwave.redis.ratelimit.core;

import com.spotwave.redis.core.RedisCache;
import com.spotwave.redis.core.RedisKeyBuild;
import com.spotwave.redis.core.RedisKeyManage;
import com.spotwave.redis.ratelimit.config.RateLimitProperties;
import com.spotwave.redis.ratelimit.enums.RateLimitDimension;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Whitelist and blacklist registry backed by static configuration, TTL-aware in-memory overrides,
 * and per-subject Redis keys (preventing shared-set TTL clobbering and permanent local lockouts).
 */
public class RateLimitAccessList {

    private final RateLimitProperties properties;
    private final RedisCache redisCache;
    private final Set<String> localWhitelist = ConcurrentHashMap.newKeySet();
    private final Map<String, Long> localBlacklistExpiryMs = new ConcurrentHashMap<>();

    public RateLimitAccessList(RateLimitProperties properties, RedisCache redisCache) {
        this.properties = properties;
        this.redisCache = redisCache;
    }

    public boolean isWhitelisted(RateLimitDimension dimension, String subject) {
        if (dimension == null || subject == null) {
            return false;
        }
        String key = formatEntry(dimension, subject);
        if (localWhitelist.contains(key) || properties.getWhitelist().contains(key) || properties.getWhitelist().contains(subject)) {
            return true;
        }
        if (redisCache != null) {
            Boolean member = redisCache.sIsMember(RedisKeyBuild.createRedisKey(RedisKeyManage.RATE_LIMIT_WHITELIST, dimension.name()), subject);
            return Boolean.TRUE.equals(member);
        }
        return false;
    }

    public boolean isBlacklisted(RateLimitDimension dimension, String subject) {
        if (dimension == null || subject == null) {
            return false;
        }
        String key = formatEntry(dimension, subject);
        Long expiry = localBlacklistExpiryMs.get(key);
        if (expiry != null) {
            if (expiry > System.currentTimeMillis()) {
                return true;
            }
            localBlacklistExpiryMs.remove(key, expiry);
        }
        if (properties.getBlacklist().contains(key) || properties.getBlacklist().contains(subject)) {
            return true;
        }
        if (redisCache != null) {
            Boolean tempBlocked = redisCache.hasKey(
                    RedisKeyBuild.createRedisKey(RedisKeyManage.RATE_LIMIT_TEMP_BLACKLIST, dimension.name(), subject)
            );
            if (Boolean.TRUE.equals(tempBlocked)) {
                return true;
            }
            Boolean member = redisCache.sIsMember(
                    RedisKeyBuild.createRedisKey(RedisKeyManage.RATE_LIMIT_BLACKLIST, dimension.name()), subject
            );
            return Boolean.TRUE.equals(member);
        }
        return false;
    }

    public void addWhitelist(RateLimitDimension dimension, String subject) {
        if (dimension == null || subject == null) {
            return;
        }
        localWhitelist.add(formatEntry(dimension, subject));
        if (redisCache != null) {
            RedisKeyBuild key = RedisKeyBuild.createRedisKey(RedisKeyManage.RATE_LIMIT_WHITELIST, dimension.name());
            redisCache.sAdd(key, subject);
        }
    }

    public void addTemporaryBlacklist(RateLimitDimension dimension, String subject, long blockSeconds) {
        if (dimension == null || subject == null || subject.isBlank()) {
            return;
        }
        long ttlSec = Math.max(1L, blockSeconds);
        localBlacklistExpiryMs.put(formatEntry(dimension, subject), System.currentTimeMillis() + ttlSec * 1000L);
        if (redisCache != null) {
            RedisKeyBuild tempKey = RedisKeyBuild.createRedisKey(
                    RedisKeyManage.RATE_LIMIT_TEMP_BLACKLIST, dimension.name(), subject
            );
            redisCache.set(tempKey, "1", ttlSec, TimeUnit.SECONDS);
        }
    }

    public void removeBlacklist(RateLimitDimension dimension, String subject) {
        if (dimension == null || subject == null) {
            return;
        }
        localBlacklistExpiryMs.remove(formatEntry(dimension, subject));
        if (redisCache != null) {
            redisCache.delete(RedisKeyBuild.createRedisKey(RedisKeyManage.RATE_LIMIT_TEMP_BLACKLIST, dimension.name(), subject));
            redisCache.sRemove(RedisKeyBuild.createRedisKey(RedisKeyManage.RATE_LIMIT_BLACKLIST, dimension.name()), subject);
        }
    }

    private String formatEntry(RateLimitDimension dimension, String subject) {
        return dimension.name() + ":" + subject;
    }
}
