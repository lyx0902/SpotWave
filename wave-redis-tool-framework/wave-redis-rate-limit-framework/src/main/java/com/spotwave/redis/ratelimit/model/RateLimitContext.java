package com.spotwave.redis.ratelimit.model;

import com.spotwave.redis.ratelimit.enums.RateLimitAlgorithm;
import com.spotwave.redis.ratelimit.enums.RateLimitDimension;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Evaluation input context for a multi-dimensional rate limit check.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RateLimitContext {

    private String scene;
    private RateLimitDimension dimension;
    private String subjectKey;
    private RateLimitAlgorithm algorithm;
    private int limit;
    private int windowSeconds;
    private int burstCapacity;
    private double refillRatePerSecond;
    private int requestedTokens;
    private Integer memberLevel;
    private String apiPath;
    private String clientIp;
    private Long userId;
    private Long shopId;
    private Long activityId;
}
