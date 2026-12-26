package com.spotwave.redisson.common.enums;

/**
 * Supported Redisson distributed lock types.
 */
public enum LockType {
    REENTRANT,
    FAIR,
    READ,
    WRITE
}
