package com.spotwave.redis.ratelimit.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Outcome of a SpotWave rate limit evaluation.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RateLimitDecision {

    private boolean allowed;
    private long remaining;
    private long retryAfterMs;
    private int effectiveLimit;
    private boolean vipBoosted;
    private boolean whitelisted;
    private boolean blacklisted;
    private String reason;
}
