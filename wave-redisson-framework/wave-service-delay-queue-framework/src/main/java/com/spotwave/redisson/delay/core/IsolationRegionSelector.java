package com.spotwave.redisson.delay.core;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Selects an isolated delay-queue partition index to eliminate single-key ZSet hotspots in Redis.
 */
public class IsolationRegionSelector {

    private final int regionCount;
    private final AtomicInteger counter = new AtomicInteger(0);

    public IsolationRegionSelector(int regionCount) {
        this.regionCount = Math.max(1, regionCount);
    }

    /**
     * Round-robin partition index in [0, regionCount - 1].
     */
    public int nextRegionIndex() {
        int current = counter.getAndIncrement();
        return Math.floorMod(current, regionCount);
    }

    /**
     * Deterministic hash-pinned partition index for a business routing key.
     */
    public int regionIndexForKey(String routingKey) {
        if (routingKey == null || routingKey.isBlank()) {
            return nextRegionIndex();
        }
        return Math.floorMod(routingKey.hashCode(), regionCount);
    }

    public String buildPartitionTopic(String baseTopic, int regionIndex) {
        return baseTopic + ":region_" + Math.floorMod(regionIndex, regionCount);
    }

    public int getRegionCount() {
        return regionCount;
    }
}
