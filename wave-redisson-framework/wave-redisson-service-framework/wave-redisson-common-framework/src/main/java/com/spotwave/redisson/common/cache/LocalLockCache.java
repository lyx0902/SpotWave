package com.spotwave.redisson.common.cache;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import java.time.Duration;
import java.util.concurrent.locks.ReentrantLock;

/**
 * JVM-local lock cache acting as a fast pre-filter before hitting remote Redisson locks.
 */
public class LocalLockCache {

    private final Cache<String, ReentrantLock> lockCache;

    public LocalLockCache() {
        this(10_000, Duration.ofMinutes(30));
    }

    public LocalLockCache(long maximumSize, Duration expireAfterAccess) {
        this.lockCache = Caffeine.newBuilder()
                .maximumSize(maximumSize)
                .expireAfterAccess(expireAfterAccess)
                .build();
    }

    /**
     * Retrieves or creates a fair JVM-local {@link ReentrantLock} for the specified business key.
     */
    public ReentrantLock getLock(String lockKey, boolean fair) {
        return lockCache.get(lockKey, k -> new ReentrantLock(fair));
    }

    public ReentrantLock getLock(String lockKey) {
        return getLock(lockKey, false);
    }

    public long estimatedSize() {
        return lockCache.estimatedSize();
    }
}
