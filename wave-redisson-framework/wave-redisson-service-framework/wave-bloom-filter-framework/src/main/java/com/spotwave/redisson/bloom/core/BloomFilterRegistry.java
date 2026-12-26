package com.spotwave.redisson.bloom.core;

import com.spotwave.redisson.bloom.config.BloomFilterProperties;
import org.redisson.api.RBloomFilter;
import org.redisson.api.RedissonClient;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Multi-business Bloom filter registry and factory managing distinct filters (shop, voucher, user, etc.).
 */
public class BloomFilterRegistry {

    private final RedissonClient redissonClient;
    private final BloomFilterProperties properties;
    private final Map<String, BloomFilterHandler> handlers = new ConcurrentHashMap<>();

    public BloomFilterRegistry(RedissonClient redissonClient, BloomFilterProperties properties) {
        this.redissonClient = redissonClient;
        this.properties = properties;
        if (properties.getFilters() != null) {
            properties.getFilters().forEach((name, spec) ->
                    register(name, spec.getExpectedInsertions(), spec.getFalseProbability()));
        }
    }

    public BloomFilterHandler register(String businessName, long expectedInsertions, double falseProbability) {
        return handlers.computeIfAbsent(businessName, key -> {
            String fullKey = properties.getKeyPrefix() + key;
            RBloomFilter<String> filter = redissonClient.getBloomFilter(fullKey);
            return new BloomFilterHandler(key, filter, expectedInsertions, falseProbability);
        });
    }

    public BloomFilterHandler getOrCreate(String businessName) {
        BloomFilterHandler existing = handlers.get(businessName);
        if (existing != null) {
            return existing;
        }
        BloomFilterProperties.FilterSpec spec = properties.getFilters().get(businessName);
        long insertions = spec != null ? spec.getExpectedInsertions() : properties.getDefaultExpectedInsertions();
        double fpp = spec != null ? spec.getFalseProbability() : properties.getDefaultFalseProbability();
        return register(businessName, insertions, fpp);
    }

    public Set<String> registeredNames() {
        return Collections.unmodifiableSet(handlers.keySet());
    }
}
