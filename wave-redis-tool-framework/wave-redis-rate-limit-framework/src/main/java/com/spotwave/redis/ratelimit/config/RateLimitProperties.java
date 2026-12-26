package com.spotwave.redis.ratelimit.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Dynamic configuration properties for SpotWave multi-dimensional rate limiting.
 */
@Data
@ConfigurationProperties(prefix = "spotwave.rate-limit")
public class RateLimitProperties {

    private boolean enabled = true;
    private int defaultSlidingLimit = 100;
    private int defaultWindowSeconds = 60;
    private int defaultBucketCapacity = 100;
    private double defaultRefillRate = 50.0;
    private long accessTokenTtlSeconds = 180L;

    /**
     * Dynamic threshold overrides keyed by "{scene}:{dimension}" or "{scene}".
     */
    private Map<String, Integer> dynamicThresholds = new HashMap<>();

    /**
     * Static configured whitelist subjects (e.g. "IP:127.0.0.1", "USER:10001").
     */
    private Set<String> whitelist = new HashSet<>();

    /**
     * Static configured blacklist subjects.
     */
    private Set<String> blacklist = new HashSet<>();

    /**
     * Consecutive violation threshold before triggering temporary penalty blacklist.
     */
    private int penaltyViolationThreshold = 5;
    private long penaltyBlockSeconds = 300L;
}
