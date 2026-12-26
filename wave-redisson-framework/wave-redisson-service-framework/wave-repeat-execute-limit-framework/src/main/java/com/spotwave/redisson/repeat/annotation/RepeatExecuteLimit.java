package com.spotwave.redisson.repeat.annotation;

import com.spotwave.common.constant.RepeatExecuteLimitConstants;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Distributed repeat-execution and idempotency guard annotation.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RepeatExecuteLimit {

    String name() default "";

    /**
     * SpEL key expressions identifying a unique business operation.
     */
    String[] keys() default {};

    /**
     * Idempotency window in seconds during which duplicate calls are rejected.
     */
    long durationTime() default RepeatExecuteLimitConstants.DEFAULT_DURATION_SECONDS;

    String message() default "请勿重复提交相同请求";
}
