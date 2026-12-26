package com.spotwave.redisson.lock.strategy;

import com.spotwave.common.enums.BaseCode;
import com.spotwave.common.exception.SpotWaveFrameException;
import lombok.extern.slf4j.Slf4j;

/**
 * Built-in lock timeout strategies for {@code @ServiceLock} and {@code ServiceLockTool}.
 */
@Slf4j
public enum LockTimeOutStrategy implements LockTimeOutHandler {

    /**
     * Immediately throws {@link SpotWaveFrameException} with {@link BaseCode#LOCK_ACQUIRE_TIMEOUT}.
     */
    FAIL {
        @Override
        public void handle(String lockName) {
            throw new SpotWaveFrameException(BaseCode.LOCK_ACQUIRE_TIMEOUT, "获取分布式锁超时: " + lockName);
        }
    },

    /**
     * Logs a warning and lets callers proceed with bounded retry or graceful degradation.
     */
    KEEP_ACQUIRE {
        @Override
        public void handle(String lockName) {
            log.warn("Lock timeout reached under KEEP_ACQUIRE strategy for key={}, retrying acquisition", lockName);
        }
    },

    /**
     * No-op timeout handler returning null / skipping guarded execution.
     */
    SKIP {
        @Override
        public void handle(String lockName) {
            log.info("Lock timeout reached under SKIP strategy for key={}", lockName);
        }
    }
}
