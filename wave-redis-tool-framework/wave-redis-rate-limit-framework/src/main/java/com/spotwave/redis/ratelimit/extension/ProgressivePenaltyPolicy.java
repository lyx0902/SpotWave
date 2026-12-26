package com.spotwave.redis.ratelimit.extension;

import com.spotwave.redis.core.RedisCache;
import com.spotwave.redis.core.RedisKeyBuild;
import com.spotwave.redis.core.RedisKeyManage;
import com.spotwave.redis.ratelimit.config.RateLimitProperties;
import com.spotwave.redis.ratelimit.core.RateLimitAccessList;
import com.spotwave.redis.ratelimit.model.RateLimitContext;
import com.spotwave.redis.ratelimit.model.RateLimitDecision;
import lombok.extern.slf4j.Slf4j;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Progressive penalty policy escalating repeated rate-limit offenders into temporary blacklists.
 */
@Slf4j
public class ProgressivePenaltyPolicy implements RateLimitPenaltyPolicy {

    private final RateLimitProperties properties;
    private final RateLimitAccessList accessList;
    private final RedisCache redisCache;
    private final Map<String, AtomicInteger> localViolationCounters = new ConcurrentHashMap<>();

    public ProgressivePenaltyPolicy(RateLimitProperties properties,
                                    RateLimitAccessList accessList,
                                    RedisCache redisCache) {
        this.properties = properties;
        this.accessList = accessList;
        this.redisCache = redisCache;
    }

    @Override
    public void onViolation(RateLimitContext context, RateLimitDecision decision) {
        if (decision.isBlacklisted()) {
            return;
        }
        int threshold = Math.max(1, properties.getPenaltyViolationThreshold());
        long count;
        if (redisCache != null) {
            RedisKeyBuild key = RedisKeyBuild.createRedisKey(
                    RedisKeyManage.RATE_LIMIT_VIOLATION,
                    context.getDimension().name(),
                    context.getSubjectKey()
            );
            Long incremented = redisCache.increment(key, 1L);
            count = incremented == null ? 1L : incremented;
            if (count == 1L) {
                redisCache.expire(key, 10L, TimeUnit.MINUTES);
            }
        } else {
            String key = context.getDimension().name() + ":" + context.getSubjectKey();
            count = localViolationCounters.computeIfAbsent(key, k -> new AtomicInteger(0)).incrementAndGet();
        }

        if (count >= threshold) {
            log.warn("Rate limit progressive penalty triggered for [dimension={}, subject={}, violations={}]",
                    context.getDimension(), context.getSubjectKey(), count);
            accessList.addTemporaryBlacklist(context.getDimension(), context.getSubjectKey(), properties.getPenaltyBlockSeconds());
        }
    }
}
