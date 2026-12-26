package com.spotwave.redisson.repeat.aspect;

import com.spotwave.common.enums.BaseCode;
import com.spotwave.common.exception.BaseException;
import com.spotwave.redis.core.RedisCache;
import com.spotwave.redis.core.RedisKeyBuild;
import com.spotwave.redis.core.RedisKeyManage;
import com.spotwave.redisson.common.cache.LocalLockCache;
import com.spotwave.redisson.common.enums.LockInfoType;
import com.spotwave.redisson.common.enums.LockType;
import com.spotwave.redisson.common.handle.LockInfoHandle;
import com.spotwave.redisson.common.handle.LockInfoHandleFactory;
import com.spotwave.redisson.common.manager.ServiceLockManager;
import com.spotwave.redisson.repeat.annotation.RepeatExecuteLimit;
import lombok.RequiredArgsConstructor;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.redisson.api.RLock;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Three-layer distributed idempotency aspect:
 * LocalLockCache fast pre-filter -> Redisson distributed lock -> Redis SET NX EX marker.
 */
@Aspect
@RequiredArgsConstructor
public class RepeatExecuteLimitAspect {

    private final LocalLockCache localLockCache;
    private final LockInfoHandleFactory lockInfoHandleFactory;
    private final ServiceLockManager serviceLockManager;
    private final RedisCache redisCache;

    @Around("@annotation(repeatLimit)")
    public Object around(ProceedingJoinPoint joinPoint, RepeatExecuteLimit repeatLimit) throws Throwable {
        LockInfoHandle handle = lockInfoHandleFactory.getLockInfoHandle(LockInfoType.REPEAT_EXECUTE_LIMIT);
        String lockName = handle.getLockName(joinPoint, repeatLimit.name(), repeatLimit.keys());
        RedisKeyBuild flagKey = RedisKeyBuild.createRedisKey(RedisKeyManage.REPEAT_LIMIT_FLAG, lockName);

        if (Boolean.TRUE.equals(redisCache.hasKey(flagKey))) {
            throw new BaseException(BaseCode.REPEAT_EXECUTE_LIMITED, repeatLimit.message());
        }

        ReentrantLock localLock = localLockCache.getLock(lockName, true);
        if (!localLock.tryLock()) {
            throw new BaseException(BaseCode.REPEAT_EXECUTE_LIMITED, repeatLimit.message());
        }

        RLock remoteLock = serviceLockManager.getLock(LockType.FAIR, lockName);
        boolean remoteLocked = false;
        try {
            remoteLocked = remoteLock.tryLock(0L, TimeUnit.SECONDS);
            if (!remoteLocked) {
                throw new BaseException(BaseCode.REPEAT_EXECUTE_LIMITED, repeatLimit.message());
            }

            long duration = Math.max(1L, repeatLimit.durationTime());
            Boolean marked = redisCache.setIfAbsent(flagKey, "1", duration, TimeUnit.SECONDS);
            if (!Boolean.TRUE.equals(marked)) {
                throw new BaseException(BaseCode.REPEAT_EXECUTE_LIMITED, repeatLimit.message());
            }
            return joinPoint.proceed();
        } finally {
            if (remoteLocked && remoteLock.isHeldByCurrentThread()) {
                remoteLock.unlock();
            }
            if (localLock.isHeldByCurrentThread()) {
                localLock.unlock();
            }
        }
    }
}
