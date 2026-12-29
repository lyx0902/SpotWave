package com.spotwave.redis.ratelimit.core;

import com.spotwave.common.enums.BaseCode;
import com.spotwave.common.exception.BaseException;
import com.spotwave.redis.core.RedisCache;
import com.spotwave.redis.core.RedisKeyBuild;
import com.spotwave.redis.core.RedisKeyManage;
import com.spotwave.redis.ratelimit.config.RateLimitProperties;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scripting.support.ResourceScriptSource;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Manages front-loaded seckill pre-authorization access tokens using {@code seckill_access_token.lua}.
 */
public class SeckillAccessTokenService {

    private final RedisCache redisCache;
    private final RateLimitProperties properties;
    private final DefaultRedisScript<List> tokenScript;

    public SeckillAccessTokenService(RedisCache redisCache, RateLimitProperties properties) {
        this.redisCache = redisCache;
        this.properties = properties;
        this.tokenScript = new DefaultRedisScript<>();
        this.tokenScript.setScriptSource(new ResourceScriptSource(new ClassPathResource("lua/seckill_access_token.lua")));
        this.tokenScript.setResultType(List.class);
    }

    public void initializeQuota(Long voucherId, int quota, long ttlSeconds) {
        RedisKeyBuild quotaKey = RedisKeyBuild.createRedisKey(RedisKeyManage.SECKILL_ACCESS_QUOTA, voucherId);
        redisCache.set(quotaKey, String.valueOf(Math.max(0, quota)), Math.max(60L, ttlSeconds), TimeUnit.SECONDS);
    }

    public void restoreQuota(Long voucherId, int delta) {
        if (voucherId == null || delta <= 0) {
            return;
        }
        RedisKeyBuild quotaKey = RedisKeyBuild.createRedisKey(RedisKeyManage.SECKILL_ACCESS_QUOTA, voucherId);
        if (Boolean.TRUE.equals(redisCache.hasKey(quotaKey))) {
            redisCache.increment(quotaKey, delta);
        }
    }

    public long getAccessTokenTtlSeconds() {
        return Math.max(30L, properties.getAccessTokenTtlSeconds());
    }

    @SuppressWarnings("unchecked")
    public String issueToken(Long voucherId, Long userId) {
        RedisKeyBuild tokenKey = RedisKeyBuild.createRedisKey(RedisKeyManage.SECKILL_ACCESS_TOKEN, voucherId, userId);
        RedisKeyBuild quotaKey = RedisKeyBuild.createRedisKey(RedisKeyManage.SECKILL_ACCESS_QUOTA, voucherId);
        String candidate = UUID.randomUUID().toString().replace("-", "");
        long ttl = Math.max(30L, properties.getAccessTokenTtlSeconds());

        List<Object> res = redisCache.executeScript(
                tokenScript,
                Arrays.asList(tokenKey.getRelKey(), quotaKey.getRelKey()),
                "ISSUE",
                candidate,
                String.valueOf(ttl)
        );
        if (res == null || res.isEmpty()) {
            throw new BaseException(BaseCode.SECKILL_ACCESS_TOKEN_LIMIT);
        }
        long code = parseLong(res.get(0));
        if (code == 1L && res.size() > 1) {
            return String.valueOf(res.get(1));
        }
        throw new BaseException(BaseCode.SECKILL_ACCESS_TOKEN_LIMIT);
    }

    @SuppressWarnings("unchecked")
    public boolean verifyAndConsume(Long voucherId, Long userId, String token) {
        if (token == null || token.isBlank()) {
            return false;
        }
        RedisKeyBuild tokenKey = RedisKeyBuild.createRedisKey(RedisKeyManage.SECKILL_ACCESS_TOKEN, voucherId, userId);
        RedisKeyBuild quotaKey = RedisKeyBuild.createRedisKey(RedisKeyManage.SECKILL_ACCESS_QUOTA, voucherId);
        List<Object> res = redisCache.executeScript(
                tokenScript,
                Arrays.asList(tokenKey.getRelKey(), quotaKey.getRelKey()),
                "VERIFY",
                token,
                "1"
        );
        return res != null && !res.isEmpty() && parseLong(res.get(0)) == 1L;
    }

    private long parseLong(Object value) {
        if (value == null) {
            return -1L;
        }
        if (value instanceof Number num) {
            return num.longValue();
        }
        return Long.parseLong(String.valueOf(value));
    }
}
