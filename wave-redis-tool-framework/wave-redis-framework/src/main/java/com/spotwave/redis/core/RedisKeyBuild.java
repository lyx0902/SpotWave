package com.spotwave.redis.core;

import com.spotwave.common.constant.WaveConstants;
import lombok.Getter;

import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Strongly-typed Redis key builder enforcing the {@code spotwave:} namespace prefix.
 */
@Getter
public final class RedisKeyBuild {

    private final String relKey;
    private final RedisKeyManage keyManage;

    private RedisKeyBuild(String relKey, RedisKeyManage keyManage) {
        this.relKey = relKey;
        this.keyManage = keyManage;
    }

    public static RedisKeyBuild createRedisKey(RedisKeyManage keyManage, Object... args) {
        Objects.requireNonNull(keyManage, "keyManage must not be null");
        String formatted = (args == null || args.length == 0)
                ? keyManage.getPattern()
                : String.format(keyManage.getPattern(), args);
        return new RedisKeyBuild(ensurePrefix(formatted), keyManage);
    }

    public static RedisKeyBuild ofRaw(String suffix) {
        Objects.requireNonNull(suffix, "suffix must not be null");
        return new RedisKeyBuild(ensurePrefix(suffix), null);
    }

    private static String ensurePrefix(String key) {
        return key.startsWith(WaveConstants.REDIS_PREFIX)
                ? key
                : WaveConstants.REDIS_PREFIX + key;
    }

    public long defaultTtl() {
        return keyManage == null ? -1L : keyManage.getDefaultTtl();
    }

    public TimeUnit defaultTimeUnit() {
        return keyManage == null ? TimeUnit.SECONDS : keyManage.getDefaultTimeUnit();
    }

    @Override
    public String toString() {
        return relKey;
    }
}
