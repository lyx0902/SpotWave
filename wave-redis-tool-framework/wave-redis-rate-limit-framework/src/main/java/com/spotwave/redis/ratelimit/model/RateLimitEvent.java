package com.spotwave.redis.ratelimit.model;

import com.spotwave.redis.ratelimit.enums.RateLimitAlgorithm;
import com.spotwave.redis.ratelimit.enums.RateLimitDimension;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Structured event emitted on every rate limit evaluation for metrics, alerting, and penalty policies.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RateLimitEvent {

    private String scene;
    private RateLimitDimension dimension;
    private String subjectKey;
    private RateLimitAlgorithm algorithm;
    private boolean allowed;
    private int effectiveLimit;
    private long remaining;
    private long retryAfterMs;
    private String reason;
    private long timestamp;
}
