package com.spotwave.redis.ratelimit.extension;

import com.spotwave.redis.ratelimit.model.RateLimitContext;
import com.spotwave.redis.ratelimit.model.RateLimitDecision;

/**
 * Extension point applying progressive penalties (e.g. temporary blacklisting) on repeated rate-limit violations.
 */
public interface RateLimitPenaltyPolicy {

    void onViolation(RateLimitContext context, RateLimitDecision decision);
}
