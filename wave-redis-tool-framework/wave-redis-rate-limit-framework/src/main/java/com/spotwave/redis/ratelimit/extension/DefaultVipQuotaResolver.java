package com.spotwave.redis.ratelimit.extension;

import com.spotwave.redis.ratelimit.model.RateLimitContext;

/**
 * Default VIP priority quota resolver boosting quotas for higher SpotWave member tiers (0-9).
 */
public class DefaultVipQuotaResolver implements VipQuotaResolver {

    @Override
    public int resolveEffectiveLimit(RateLimitContext context, int baseLimit) {
        int safeBase = Math.max(1, baseLimit);
        Integer level = context.getMemberLevel();
        if (level == null || level < 3) {
            return safeBase;
        }
        if (level >= 8) {
            return (int) Math.ceil(safeBase * 2.0);
        }
        if (level >= 5) {
            return (int) Math.ceil(safeBase * 1.5);
        }
        return (int) Math.ceil(safeBase * 1.2);
    }
}
