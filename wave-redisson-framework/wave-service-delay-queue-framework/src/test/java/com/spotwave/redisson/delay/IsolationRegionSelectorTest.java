package com.spotwave.redisson.delay;

import com.spotwave.redisson.delay.core.IsolationRegionSelector;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IsolationRegionSelectorTest {

    @Test
    void shouldDistributePartitionsEvenlyAndDeterministically() {
        IsolationRegionSelector selector = new IsolationRegionSelector(4);
        Set<Integer> roundRobinIndices = new HashSet<>();
        for (int i = 0; i < 8; i++) {
            roundRobinIndices.add(selector.nextRegionIndex());
        }
        assertEquals(Set.of(0, 1, 2, 3), roundRobinIndices);

        int idx1 = selector.regionIndexForKey("voucher:1001");
        int idx2 = selector.regionIndexForKey("voucher:1001");
        assertEquals(idx1, idx2);
        assertTrue(selector.buildPartitionTopic("seckill_reminder", idx1).startsWith("seckill_reminder:region_"));
    }
}
