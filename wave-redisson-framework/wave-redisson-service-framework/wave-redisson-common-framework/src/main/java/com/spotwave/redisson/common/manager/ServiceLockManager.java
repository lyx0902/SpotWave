package com.spotwave.redisson.common.manager;

import com.spotwave.redisson.common.enums.LockType;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;

/**
 * Acquires the appropriate Redisson {@link RLock} variant for Reentrant, Fair, Read, and Write locks.
 */
public class ServiceLockManager {

    private final RedissonClient redissonClient;

    public ServiceLockManager(RedissonClient redissonClient) {
        this.redissonClient = redissonClient;
    }

    public RLock getLock(LockType lockType, String lockName) {
        LockType effective = lockType == null ? LockType.REENTRANT : lockType;
        return switch (effective) {
            case REENTRANT -> redissonClient.getLock(lockName);
            case FAIR -> redissonClient.getFairLock(lockName);
            case READ -> redissonClient.getReadWriteLock(lockName).readLock();
            case WRITE -> redissonClient.getReadWriteLock(lockName).writeLock();
        };
    }
}
