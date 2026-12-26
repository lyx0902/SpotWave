package com.spotwave.redis.ratelimit.annotation;

import com.spotwave.redis.ratelimit.enums.RateLimitAlgorithm;
import com.spotwave.redis.ratelimit.enums.RateLimitDimension;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declarative multi-dimensional rate-limit guard for controller or service entrypoints.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface WaveRateLimit {

    String scene() default "default";

    RateLimitDimension dimension() default RateLimitDimension.IP;

    RateLimitAlgorithm algorithm() default RateLimitAlgorithm.SLIDING_WINDOW;

    /**
     * Optional SpEL expression resolving the subject key (e.g. "#voucherId", "#dto.shopId").
     */
    String subjectExpression() default "";

    int limit() default 100;

    int windowSeconds() default 60;

    int burstCapacity() default 100;

    double refillRatePerSecond() default 50.0;

    String message() default "请求过于频繁，请稍后再试";
}
