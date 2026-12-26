package com.spotwave.redisson.bloom.core;

import lombok.Getter;
import org.redisson.api.RBloomFilter;

import java.util.Collection;

/**
 * Business-scoped Bloom filter wrapper over Redisson {@link RBloomFilter}.
 */
public class BloomFilterHandler {

    @Getter
    private final String name;
    private final RBloomFilter<String> bloomFilter;
    private final long expectedInsertions;
    private final double falseProbability;

    public BloomFilterHandler(String name,
                              RBloomFilter<String> bloomFilter,
                              long expectedInsertions,
                              double falseProbability) {
        this.name = name;
        this.bloomFilter = bloomFilter;
        this.expectedInsertions = expectedInsertions;
        this.falseProbability = falseProbability;
        this.bloomFilter.tryInit(expectedInsertions, falseProbability);
    }

    public boolean add(String value) {
        return value != null && bloomFilter.add(value);
    }

    public long addAll(Collection<String> values) {
        if (values == null || values.isEmpty()) {
            return 0L;
        }
        return bloomFilter.add(values);
    }

    public boolean contains(String value) {
        return value != null && bloomFilter.contains(value);
    }

    public long count() {
        return bloomFilter.count();
    }

    public boolean deleteAndReinit() {
        bloomFilter.delete();
        return bloomFilter.tryInit(expectedInsertions, falseProbability);
    }
}
