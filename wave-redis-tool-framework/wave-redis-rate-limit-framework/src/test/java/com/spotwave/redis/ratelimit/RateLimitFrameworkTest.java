package com.spotwave.redis.ratelimit;

import com.spotwave.redis.core.RedisCache;
import com.spotwave.redis.ratelimit.config.RateLimitProperties;
import com.spotwave.redis.ratelimit.core.RateLimitAccessList;
import com.spotwave.redis.ratelimit.core.RateLimitService;
import com.spotwave.redis.ratelimit.core.SeckillAccessTokenService;
import com.spotwave.redis.ratelimit.enums.RateLimitAlgorithm;
import com.spotwave.redis.ratelimit.enums.RateLimitDimension;
import com.spotwave.redis.ratelimit.extension.DefaultVipQuotaResolver;
import com.spotwave.redis.ratelimit.extension.DynamicThresholdProvider;
import com.spotwave.redis.ratelimit.extension.ProgressivePenaltyPolicy;
import com.spotwave.redis.ratelimit.model.RateLimitContext;
import com.spotwave.redis.ratelimit.model.RateLimitDecision;
import com.spotwave.redis.ratelimit.model.RateLimitEvent;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.script.RedisScript;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RateLimitFrameworkTest {

    @Test
    @SuppressWarnings("unchecked")
    void shouldApplyVipBoostDynamicThresholdAndProgressivePenalty() {
        RedisCache redisCache = mock(RedisCache.class);
        when(redisCache.sIsMember(any(), any())).thenReturn(false);
        when(redisCache.increment(any(), any(Long.class))).thenReturn(1L, 2L);
        when(redisCache.executeScript(any(RedisScript.class), anyList(), any(), any(), any(), any()))
                .thenReturn(List.of(1L, 1L, 19L, 0L))
                .thenReturn(List.of(0L, 20L, 0L, 1500L))
                .thenReturn(List.of(0L, 20L, 0L, 1200L));

        RateLimitProperties props = new RateLimitProperties();
        props.setPenaltyViolationThreshold(2);
        RateLimitAccessList accessList = new RateLimitAccessList(props, redisCache);
        DynamicThresholdProvider thresholdProvider = new DynamicThresholdProvider.Default(props);
        thresholdProvider.updateThreshold("seckill:USER", 10);

        List<RateLimitEvent> events = new ArrayList<>();
        RateLimitService service = new RateLimitService(
                redisCache,
                props,
                accessList,
                new DefaultVipQuotaResolver(),
                thresholdProvider,
                List.of(events::add),
                new ProgressivePenaltyPolicy(props, accessList, redisCache)
        );

        RateLimitContext vipCtx = RateLimitContext.builder()
                .scene("seckill")
                .dimension(RateLimitDimension.USER)
                .subjectKey("user-88")
                .algorithm(RateLimitAlgorithm.SLIDING_WINDOW)
                .limit(5)
                .windowSeconds(60)
                .memberLevel(8)
                .build();

        RateLimitDecision first = service.evaluate(vipCtx);
        assertTrue(first.isAllowed());
        assertTrue(first.isVipBoosted());
        assertEquals(20, first.getEffectiveLimit()); // dynamic=10 * 2.0 VIP level 8

        RateLimitDecision second = service.evaluate(vipCtx);
        assertFalse(second.isAllowed());
        assertFalse(second.isBlacklisted());

        RateLimitDecision third = service.evaluate(vipCtx);
        assertFalse(third.isAllowed());

        // Fourth attempt should now be rejected directly by progressive penalty blacklist
        RateLimitDecision fourth = service.evaluate(vipCtx);
        assertFalse(fourth.isAllowed());
        assertTrue(fourth.isBlacklisted());
        assertEquals(4, events.size());
    }

    @Test
    void whitelistShouldBypassRateLimiter() {
        RedisCache redisCache = mock(RedisCache.class);
        RateLimitProperties props = new RateLimitProperties();
        RateLimitAccessList accessList = new RateLimitAccessList(props, null);
        accessList.addWhitelist(RateLimitDimension.IP, "10.0.0.1");

        RateLimitService service = new RateLimitService(
                redisCache, props, accessList, new DefaultVipQuotaResolver(),
                new DynamicThresholdProvider.Default(props), List.of(), null
        );
        RateLimitDecision decision = service.evaluate(RateLimitContext.builder()
                .scene("shop")
                .dimension(RateLimitDimension.IP)
                .subjectKey("10.0.0.1")
                .build());

        assertTrue(decision.isAllowed());
        assertTrue(decision.isWhitelisted());
    }

    @Test
    @SuppressWarnings("unchecked")
    void seckillAccessTokenShouldIssueAndVerifyViaLua() {
        RedisCache redisCache = mock(RedisCache.class);
        when(redisCache.executeScript(any(RedisScript.class), anyList(), any(), any(), any()))
                .thenReturn(List.of(1L, "tok_abc123"))
                .thenReturn(List.of(1L, "VALID"));

        SeckillAccessTokenService tokenService = new SeckillAccessTokenService(redisCache, new RateLimitProperties());
        String token = tokenService.issueToken(1001L, 42L);
        assertNotNull(token);
        assertEquals("tok_abc123", token);
        assertTrue(tokenService.verifyAndConsume(1001L, 42L, token));
    }

    @Test
    @SuppressWarnings("unchecked")
    void activityDimensionMustNeverBeBlacklistedAndMustIgnoreVipBoost() {
        RedisCache redisCache = mock(RedisCache.class);
        when(redisCache.sIsMember(any(), any())).thenReturn(false);
        when(redisCache.hasKey(any())).thenReturn(false);
        when(redisCache.executeScript(any(RedisScript.class), anyList(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(0L, 0L, 500L));

        RateLimitProperties props = new RateLimitProperties();
        props.setPenaltyViolationThreshold(1);
        props.setPenaltyBlockSeconds(300);
        RateLimitAccessList accessList = new RateLimitAccessList(props, redisCache);

        RateLimitService service = new RateLimitService(
                redisCache, props, accessList, new DefaultVipQuotaResolver(),
                new DynamicThresholdProvider.Default(props), List.of(),
                new ProgressivePenaltyPolicy(props, accessList, redisCache)
        );

        RateLimitContext actCtx = RateLimitContext.builder()
                .scene("seckill_order")
                .dimension(RateLimitDimension.ACTIVITY)
                .subjectKey("2001")
                .algorithm(RateLimitAlgorithm.TOKEN_BUCKET)
                .limit(500)
                .burstCapacity(500)
                .windowSeconds(10)
                .memberLevel(8)
                .build();

        RateLimitDecision first = service.evaluate(actCtx);
        assertFalse(first.isAllowed());
        assertFalse(first.isVipBoosted());
        assertEquals(500, first.getEffectiveLimit());
        // Must NOT blacklist global ACTIVITY resource even after exceeding penalty threshold
        assertFalse(accessList.isBlacklisted(RateLimitDimension.ACTIVITY, "2001"));
    }

    @Test
    void temporaryBlacklistShouldExpireLocally() throws Exception {
        RateLimitProperties props = new RateLimitProperties();
        RateLimitAccessList accessList = new RateLimitAccessList(props, null);
        accessList.addTemporaryBlacklist(RateLimitDimension.IP, "127.0.0.1", 1L);
        assertTrue(accessList.isBlacklisted(RateLimitDimension.IP, "127.0.0.1"));
        Thread.sleep(1100L);
        assertFalse(accessList.isBlacklisted(RateLimitDimension.IP, "127.0.0.1"));
    }
}
