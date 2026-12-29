package com.spotwave.redis.ratelimit.core;

import com.spotwave.redis.core.RedisCache;
import com.spotwave.redis.core.RedisKeyBuild;
import com.spotwave.redis.core.RedisKeyManage;
import com.spotwave.redis.ratelimit.config.RateLimitProperties;
import com.spotwave.redis.ratelimit.enums.RateLimitAlgorithm;
import com.spotwave.redis.ratelimit.enums.RateLimitDimension;
import com.spotwave.redis.ratelimit.extension.DynamicThresholdProvider;
import com.spotwave.redis.ratelimit.extension.RateLimitEventListener;
import com.spotwave.redis.ratelimit.extension.RateLimitPenaltyPolicy;
import com.spotwave.redis.ratelimit.extension.VipQuotaResolver;
import com.spotwave.redis.ratelimit.model.RateLimitContext;
import com.spotwave.redis.ratelimit.model.RateLimitDecision;
import com.spotwave.redis.ratelimit.model.RateLimitEvent;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scripting.support.ResourceScriptSource;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * Multi-dimensional Redis Lua rate limiter supporting sliding window, token bucket,
 * VIP priority quotas, dynamic thresholds, access lists, event hooks, and progressive penalties.
 */
public class RateLimitService {

    private final RedisCache redisCache;
    private final RateLimitProperties properties;
    private final RateLimitAccessList accessList;
    private final VipQuotaResolver vipQuotaResolver;
    private final DynamicThresholdProvider thresholdProvider;
    private final List<RateLimitEventListener> eventListeners;
    private final RateLimitPenaltyPolicy penaltyPolicy;

    private final DefaultRedisScript<List> slidingScript;
    private final DefaultRedisScript<List> tokenBucketScript;

    public RateLimitService(RedisCache redisCache,
                            RateLimitProperties properties,
                            RateLimitAccessList accessList,
                            VipQuotaResolver vipQuotaResolver,
                            DynamicThresholdProvider thresholdProvider,
                            List<RateLimitEventListener> eventListeners,
                            RateLimitPenaltyPolicy penaltyPolicy) {
        this.redisCache = redisCache;
        this.properties = properties;
        this.accessList = accessList;
        this.vipQuotaResolver = vipQuotaResolver;
        this.thresholdProvider = thresholdProvider;
        this.eventListeners = eventListeners == null ? Collections.emptyList() : eventListeners;
        this.penaltyPolicy = penaltyPolicy;

        this.slidingScript = new DefaultRedisScript<>();
        this.slidingScript.setScriptSource(new ResourceScriptSource(new ClassPathResource("lua/rateLimitSliding.lua")));
        this.slidingScript.setResultType(List.class);

        this.tokenBucketScript = new DefaultRedisScript<>();
        this.tokenBucketScript.setScriptSource(new ResourceScriptSource(new ClassPathResource("lua/tokenBucket.lua")));
        this.tokenBucketScript.setResultType(List.class);
    }

    public RateLimitDecision evaluate(RateLimitContext context) {
        if (!properties.isEnabled()) {
            return RateLimitDecision.builder()
                    .allowed(true)
                    .remaining(Long.MAX_VALUE)
                    .effectiveLimit(context.getLimit())
                    .reason("RATE_LIMIT_DISABLED")
                    .build();
        }

        String subject = (context.getSubjectKey() == null || context.getSubjectKey().isBlank())
                ? "anonymous"
                : context.getSubjectKey();
        if (context.getSubjectKey() == null || context.getSubjectKey().isBlank()) {
            context.setSubjectKey(subject);
        }
        if (accessList.isWhitelisted(context.getDimension(), subject)) {
            RateLimitDecision decision = RateLimitDecision.builder()
                    .allowed(true)
                    .whitelisted(true)
                    .remaining(Long.MAX_VALUE)
                    .effectiveLimit(Integer.MAX_VALUE)
                    .reason("WHITELISTED")
                    .build();
            publishEvent(context, decision);
            return decision;
        }

        if (accessList.isBlacklisted(context.getDimension(), subject)) {
            RateLimitDecision decision = RateLimitDecision.builder()
                    .allowed(false)
                    .blacklisted(true)
                    .remaining(0L)
                    .retryAfterMs(properties.getPenaltyBlockSeconds() * 1000L)
                    .effectiveLimit(0)
                    .reason("BLACKLISTED")
                    .build();
            publishEvent(context, decision);
            return decision;
        }

        String scene = context.getScene() == null ? "default" : context.getScene();
        int baseLimit = context.getLimit() > 0 ? context.getLimit() : properties.getDefaultSlidingLimit();
        int dynamicLimit = thresholdProvider.resolveLimit(scene, context.getDimension(), baseLimit);
        boolean actorDimension = context.getDimension() == RateLimitDimension.USER
                || context.getDimension() == RateLimitDimension.IP;
        int effectiveLimit = actorDimension
                ? vipQuotaResolver.resolveEffectiveLimit(context, dynamicLimit)
                : dynamicLimit;
        boolean vipBoosted = effectiveLimit > dynamicLimit;

        RateLimitAlgorithm algorithm = context.getAlgorithm() == null
                ? RateLimitAlgorithm.SLIDING_WINDOW
                : context.getAlgorithm();

        RateLimitDecision decision = algorithm == RateLimitAlgorithm.TOKEN_BUCKET
                ? executeTokenBucket(context, subject, effectiveLimit, vipBoosted)
                : executeSlidingWindow(context, subject, effectiveLimit, vipBoosted);

        publishEvent(context, decision);
        if (!decision.isAllowed() && penaltyPolicy != null) {
            penaltyPolicy.onViolation(context, decision);
        }
        return decision;
    }

    @SuppressWarnings("unchecked")
    private RateLimitDecision executeSlidingWindow(RateLimitContext context,
                                                   String subject,
                                                   int effectiveLimit,
                                                   boolean vipBoosted) {
        int windowSec = context.getWindowSeconds() > 0
                ? context.getWindowSeconds()
                : properties.getDefaultWindowSeconds();
        RedisKeyBuild key = RedisKeyBuild.createRedisKey(
                RedisKeyManage.RATE_LIMIT_SLIDING,
                context.getDimension().name() + ":" + (context.getScene() == null ? "default" : context.getScene()),
                subject
        );
        String member = System.currentTimeMillis() + ":" + UUID.randomUUID().toString().substring(0, 8);
        List<Object> res = redisCache.executeScript(
                slidingScript,
                Collections.singletonList(key.getRelKey()),
                String.valueOf(windowSec * 1000L),
                String.valueOf(effectiveLimit),
                "0",
                member
        );

        boolean allowed = res != null && !res.isEmpty() && parseLong(res.get(0)) == 1L;
        long remaining = (res != null && res.size() > 2) ? parseLong(res.get(2)) : 0L;
        long retryAfterMs = (res != null && res.size() > 3) ? parseLong(res.get(3)) : windowSec * 1000L;

        return RateLimitDecision.builder()
                .allowed(allowed)
                .remaining(remaining)
                .retryAfterMs(retryAfterMs)
                .effectiveLimit(effectiveLimit)
                .vipBoosted(vipBoosted)
                .reason(allowed ? "ALLOWED" : "SLIDING_WINDOW_EXCEEDED")
                .build();
    }

    @SuppressWarnings("unchecked")
    private RateLimitDecision executeTokenBucket(RateLimitContext context,
                                                 String subject,
                                                 int effectiveLimit,
                                                 boolean vipBoosted) {
        int capacity = Math.max(effectiveLimit, context.getBurstCapacity());
        double refillRate = context.getRefillRatePerSecond() > 0
                ? context.getRefillRatePerSecond()
                : Math.max(1.0, effectiveLimit / (double) Math.max(1, context.getWindowSeconds()));
        if (vipBoosted && context.getRefillRatePerSecond() > 0 && context.getLimit() > 0) {
            refillRate = refillRate * ((double) effectiveLimit / context.getLimit());
        }
        int requested = Math.max(1, context.getRequestedTokens());
        int ttlSec = Math.max(60, context.getWindowSeconds() * 2);

        RedisKeyBuild key = RedisKeyBuild.createRedisKey(
                RedisKeyManage.RATE_LIMIT_BUCKET,
                context.getDimension().name() + ":" + (context.getScene() == null ? "default" : context.getScene()),
                subject
        );
        List<Object> res = redisCache.executeScript(
                tokenBucketScript,
                Collections.singletonList(key.getRelKey()),
                String.valueOf(capacity),
                String.valueOf(refillRate),
                String.valueOf(requested),
                "0",
                String.valueOf(ttlSec)
        );

        boolean allowed = res != null && !res.isEmpty() && parseLong(res.get(0)) == 1L;
        long remaining = (res != null && res.size() > 1) ? parseLong(res.get(1)) : 0L;
        long retryAfterMs = (res != null && res.size() > 2) ? parseLong(res.get(2)) : 1000L;

        return RateLimitDecision.builder()
                .allowed(allowed)
                .remaining(remaining)
                .retryAfterMs(retryAfterMs)
                .effectiveLimit(capacity)
                .vipBoosted(vipBoosted)
                .reason(allowed ? "ALLOWED" : "TOKEN_BUCKET_EMPTY")
                .build();
    }

    private void publishEvent(RateLimitContext context, RateLimitDecision decision) {
        if (eventListeners.isEmpty()) {
            return;
        }
        RateLimitEvent event = RateLimitEvent.builder()
                .scene(context.getScene())
                .dimension(context.getDimension())
                .subjectKey(context.getSubjectKey())
                .algorithm(context.getAlgorithm())
                .allowed(decision.isAllowed())
                .effectiveLimit(decision.getEffectiveLimit())
                .remaining(decision.getRemaining())
                .retryAfterMs(decision.getRetryAfterMs())
                .reason(decision.getReason())
                .timestamp(System.currentTimeMillis())
                .build();
        for (RateLimitEventListener listener : eventListeners) {
            listener.onDecision(event);
        }
    }

    private long parseLong(Object value) {
        if (value == null) {
            return 0L;
        }
        if (value instanceof Number num) {
            return num.longValue();
        }
        return Long.parseLong(String.valueOf(value));
    }
}
