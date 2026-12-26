package com.spotwave.redisson.lock.core;

import com.spotwave.common.enums.BaseCode;
import com.spotwave.common.exception.SpotWaveFrameException;
import com.spotwave.redisson.common.cache.LocalLockCache;
import com.spotwave.redisson.common.enums.LockInfoType;
import com.spotwave.redisson.common.enums.LockType;
import com.spotwave.redisson.common.handle.LockInfoHandleFactory;
import com.spotwave.redisson.common.manager.ServiceLockManager;
import com.spotwave.redisson.lock.strategy.LockTimeOutHandler;
import com.spotwave.redisson.lock.strategy.LockTimeOutStrategy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * Programmatic distributed lock helper supporting 4 lock types, JVM-local pre-locking, and timeout policies.
 */
@Slf4j
@RequiredArgsConstructor
public class ServiceLockTool {

    private static final int MAX_KEEP_ACQUIRE_RETRIES = 3;

    private final LockInfoHandleFactory lockInfoHandleFactory;
    private final ServiceLockManager serviceLockManager;
    private final LocalLockCache localLockCache;

    public <T> T execute(LockType lockType, String name, String[] keys, Supplier<T> task) {
        String lockName = lockInfoHandleFactory.getLockInfoHandle(LockInfoType.SERVICE_LOCK).simpleGetLockName(name, keys);
        return executeByFullKey(lockType, lockName, 10L, -1L, TimeUnit.SECONDS, LockTimeOutStrategy.FAIL, true, task);
    }

    public void executeVoid(LockType lockType, String name, String[] keys, Runnable task) {
        execute(lockType, name, keys, () -> {
            task.run();
            return null;
        });
    }

    public <T> T executeByFullKey(LockType lockType,
                                  String lockName,
                                  long waitTime,
                                  long leaseTime,
                                  TimeUnit timeUnit,
                                  LockTimeOutHandler timeoutHandler,
                                  boolean useLocalPreLock,
                                  Supplier<T> task) {
        boolean shouldLocalLock = useLocalPreLock && (lockType == LockType.REENTRANT || lockType == LockType.FAIR);
        ReentrantLock localLock = shouldLocalLock ? localLockCache.getLock(lockName, lockType == LockType.FAIR) : null;
        boolean localLocked = false;
        RLock distributedLock = serviceLockManager.getLock(lockType, lockName);
        boolean remoteLocked = false;

        try {
            if (localLock != null) {
                localLocked = localLock.tryLock(waitTime, timeUnit);
                if (!localLocked) {
                    return handleTimeout(timeoutHandler, lockName, lockType, waitTime, leaseTime, timeUnit, task);
                }
            }

            remoteLocked = tryAcquireRemote(distributedLock, waitTime, leaseTime, timeUnit, timeoutHandler, lockName);
            if (!remoteLocked) {
                if (timeoutHandler != null) {
                    timeoutHandler.handle(lockName);
                }
                return null;
            }
            return task.get();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new SpotWaveFrameException(BaseCode.LOCK_ACQUIRE_TIMEOUT, ex);
        } finally {
            if (remoteLocked && distributedLock.isHeldByCurrentThread()) {
                distributedLock.unlock();
            }
            if (localLocked && localLock.isHeldByCurrentThread()) {
                localLock.unlock();
            }
        }
    }

    private boolean tryAcquireRemote(RLock lock,
                                     long waitTime,
                                     long leaseTime,
                                     TimeUnit timeUnit,
                                     LockTimeOutHandler timeoutHandler,
                                     String lockName) throws InterruptedException {
        boolean acquired = leaseTime > 0
                ? lock.tryLock(waitTime, leaseTime, timeUnit)
                : lock.tryLock(waitTime, timeUnit);
        if (acquired) {
            return true;
        }
        if (timeoutHandler == LockTimeOutStrategy.KEEP_ACQUIRE) {
            for (int attempt = 1; attempt <= MAX_KEEP_ACQUIRE_RETRIES; attempt++) {
                timeoutHandler.handle(lockName);
                acquired = leaseTime > 0
                        ? lock.tryLock(waitTime, leaseTime, timeUnit)
                        : lock.tryLock(waitTime, timeUnit);
                if (acquired) {
                    return true;
                }
            }
            throw new SpotWaveFrameException(BaseCode.LOCK_ACQUIRE_TIMEOUT, "持续重试后仍未获取锁: " + lockName);
        }
        return false;
    }

    private <T> T handleTimeout(LockTimeOutHandler timeoutHandler,
                                String lockName,
                                LockType lockType,
                                long waitTime,
                                long leaseTime,
                                TimeUnit timeUnit,
                                Supplier<T> task) {
        if (timeoutHandler == LockTimeOutStrategy.KEEP_ACQUIRE) {
            return executeByFullKey(lockType, lockName, waitTime, leaseTime, timeUnit, LockTimeOutStrategy.FAIL, false, task);
        }
        if (timeoutHandler != null) {
            timeoutHandler.handle(lockName);
        }
        return null;
    }
}
