package com.spotwave.redis.ratelimit.extension;

import com.spotwave.redis.ratelimit.model.RateLimitContext;

/**
 * Extension point computing VIP priority quota boosts based on user member tier.
 */
public interface VipQuotaResolver {

    /**
     * Returns adjusted rate limit quota for the given context.
     */
    int resolveEffectiveLimit(RateLimitContext context, int baseLimit);
}
