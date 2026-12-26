package com.spotwave.redis.ratelimit.core;

import com.spotwave.redis.core.RedisCache;
import com.spotwave.redis.core.RedisKeyBuild;
import com.spotwave.redis.core.RedisKeyManage;
import com.spotwave.redis.ratelimit.config.RateLimitProperties;
import com.spotwave.redis.ratelimit.enums.RateLimitDimension;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Whitelist and blacklist registry backed by static configuration, in-memory overrides, and Redis sets.
 */
public class RateLimitAccessList {

    private final RateLimitProperties properties;
    private final RedisCache redisCache;
    private final Set<String> localWhitelist = ConcurrentHashMap.newKeySet();
    private final Set<String> localBlacklist = ConcurrentHashMap.newKeySet();

    public RateLimitAccessList(RateLimitProperties properties, RedisCache redisCache) {
        this.properties = properties;
        this.redisCache = redisCache;
    }

    public boolean isWhitelisted(RateLimitDimension dimension, String subject) {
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
        String key = formatEntry(dimension, subject);
        if (localBlacklist.contains(key) || properties.getBlacklist().contains(key) || properties.getBlacklist().contains(subject)) {
            return true;
        }
        if (redisCache != null) {
            Boolean member = redisCache.sIsMember(RedisKeyBuild.createRedisKey(RedisKeyManage.RATE_LIMIT_BLACKLIST, dimension.name()), subject);
            return Boolean.TRUE.equals(member);
        }
        return false;
    }

    public void addWhitelist(RateLimitDimension dimension, String subject) {
        localWhitelist.add(formatEntry(dimension, subject));
        if (redisCache != null) {
            RedisKeyBuild key = RedisKeyBuild.createRedisKey(RedisKeyManage.RATE_LIMIT_WHITELIST, dimension.name());
            redisCache.sAdd(key, subject);
        }
    }

    public void addTemporaryBlacklist(RateLimitDimension dimension, String subject, long blockSeconds) {
        localBlacklist.add(formatEntry(dimension, subject));
        if (redisCache != null) {
            RedisKeyBuild key = RedisKeyBuild.createRedisKey(RedisKeyManage.RATE_LIMIT_BLACKLIST, dimension.name());
            redisCache.sAdd(key, subject);
            redisCache.expire(key, Math.max(blockSeconds, 30L), TimeUnit.SECONDS);
        }
    }

    public void removeBlacklist(RateLimitDimension dimension, String subject) {
        localBlacklist.remove(formatEntry(dimension, subject));
        if (redisCache != null) {
            redisCache.sRemove(RedisKeyBuild.createRedisKey(RedisKeyManage.RATE_LIMIT_BLACKLIST, dimension.name()), subject);
        }
    }

    private String formatEntry(RateLimitDimension dimension, String subject) {
        return dimension.name() + ":" + subject;
    }
}
