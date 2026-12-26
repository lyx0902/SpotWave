package com.spotwave.redis.ratelimit.enums;

/**
 * Rate limiting target dimensions supported by SpotWave.
 */
public enum RateLimitDimension {
    IP,
    USER,
    API,
    SHOP,
    ACTIVITY
}
