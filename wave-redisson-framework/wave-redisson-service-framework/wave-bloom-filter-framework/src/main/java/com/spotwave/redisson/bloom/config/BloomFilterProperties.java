package com.spotwave.redisson.bloom.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Configurable multi-business Redisson Bloom filter definitions.
 */
@Data
@ConfigurationProperties(prefix = "spotwave.bloom-filter")
public class BloomFilterProperties {

    private boolean enabled = true;
    private String keyPrefix = "spotwave:bloom:";
    private long defaultExpectedInsertions = 100_000L;
    private double defaultFalseProbability = 0.01;

    private Map<String, FilterSpec> filters = new LinkedHashMap<>();

    @Data
    public static class FilterSpec {
        private long expectedInsertions = 100_000L;
        private double falseProbability = 0.01;
    }
}
