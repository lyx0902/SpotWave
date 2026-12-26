package com.spotwave.redis.ratelimit.enums;

/**
 * Rate limiting algorithm selection.
 */
public enum RateLimitAlgorithm {
    SLIDING_WINDOW,
    TOKEN_BUCKET
}
