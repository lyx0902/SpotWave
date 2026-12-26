package com.spotwave.core.cache;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Expiry;
import com.spotwave.common.util.DateUtils;
import org.checkerframework.checker.index.qual.NonNegative;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.concurrent.TimeUnit;

/**
 * Caffeine local cache for hot seckill voucher metadata.
 * Enforces {@code maximumSize = 10000} and dynamic {@link Expiry} aligned to each voucher's {@code endTime}.
 */
@Component
public class SeckillVoucherLocalCache {

    public static final long MAX_SIZE = 10_000L;
    private static final long MIN_EXPIRE_SECONDS = 30L;
    private static final long MAX_EXPIRE_SECONDS = TimeUnit.HOURS.toSeconds(24);

    private final Cache<Long, SeckillVoucherCacheValue> cache;

    public SeckillVoucherLocalCache() {
        this.cache = Caffeine.newBuilder()
                .maximumSize(MAX_SIZE)
                .expireAfter(new VoucherEndTimeExpiry())
                .build();
    }

    public SeckillVoucherCacheValue get(Long voucherId) {
        return voucherId == null ? null : cache.getIfPresent(voucherId);
    }

    public void put(Long voucherId, SeckillVoucherCacheValue value) {
        if (voucherId != null && value != null) {
            cache.put(voucherId, value);
        }
    }

    public void evict(Long voucherId) {
        if (voucherId != null) {
            cache.invalidate(voucherId);
        }
    }

    public void evictAll() {
        cache.invalidateAll();
    }

    public long estimatedSize() {
        return cache.estimatedSize();
    }

    /**
     * Computes dynamic Caffeine TTL in nanoseconds based on {@code value.getEndTime()}.
     */
    public static long computeExpireNanos(SeckillVoucherCacheValue value, LocalDateTime now) {
        if (value == null || value.getEndTime() == null) {
            return TimeUnit.MINUTES.toNanos(10);
        }
        long remainingSec = Duration.between(now, value.getEndTime()).getSeconds();
        if (remainingSec <= 0) {
            return TimeUnit.SECONDS.toNanos(MIN_EXPIRE_SECONDS);
        }
        long boundedSec = Math.min(Math.max(remainingSec, MIN_EXPIRE_SECONDS), MAX_EXPIRE_SECONDS);
        return TimeUnit.SECONDS.toNanos(boundedSec);
    }

    private static final class VoucherEndTimeExpiry implements Expiry<Long, SeckillVoucherCacheValue> {

        @Override
        public long expireAfterCreate(Long key, SeckillVoucherCacheValue value, long currentTime) {
            return computeExpireNanos(value, DateUtils.now());
        }

        @Override
        public long expireAfterUpdate(Long key, SeckillVoucherCacheValue value, long currentTime,
                                      @NonNegative long currentDuration) {
            return computeExpireNanos(value, DateUtils.now());
        }

        @Override
        public long expireAfterRead(Long key, SeckillVoucherCacheValue value, long currentTime,
                                    @NonNegative long currentDuration) {
            return currentDuration;
        }
    }
}
