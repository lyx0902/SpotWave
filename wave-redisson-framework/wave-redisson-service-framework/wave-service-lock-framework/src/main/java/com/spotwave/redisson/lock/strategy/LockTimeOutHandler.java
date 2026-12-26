package com.spotwave.redisson.lock.strategy;

/**
 * Callback invoked when acquiring a distributed lock exceeds its configured wait timeout.
 */
@FunctionalInterface
public interface LockTimeOutHandler {

    void handle(String lockName);
}
