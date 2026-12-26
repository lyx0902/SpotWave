package com.spotwave.redisson.lock.annotation;

import com.spotwave.common.constant.LockConstants;
import com.spotwave.redisson.common.enums.LockType;
import com.spotwave.redisson.lock.strategy.LockTimeOutStrategy;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.concurrent.TimeUnit;

/**
 * Declarative distributed lock annotation supporting Reentrant, Fair, Read, and Write locks.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface ServiceLock {

    LockType lockType() default LockType.REENTRANT;

    String name() default "";

    /**
     * SpEL key expressions evaluated against method parameters (e.g. {"#voucherId", "#dto.userId"}).
     */
    String[] keys() default {};

    long waitTime() default LockConstants.DEFAULT_WAIT_TIME_SECONDS;

    /**
     * Lease time; -1 enables Redisson watchdog auto-renewal.
     */
    long leaseTime() default -1L;

    TimeUnit timeUnit() default TimeUnit.SECONDS;

    LockTimeOutStrategy lockTimeoutStrategy() default LockTimeOutStrategy.FAIL;

    /**
     * Optional Spring bean name of a custom {@link com.spotwave.redisson.lock.strategy.LockTimeOutHandler}.
     */
    String customLockTimeoutStrategy() default "";

    /**
     * Whether to pre-filter same-JVM threads using {@code LocalLockCache}.
     */
    boolean useLocalPreLock() default true;
}
