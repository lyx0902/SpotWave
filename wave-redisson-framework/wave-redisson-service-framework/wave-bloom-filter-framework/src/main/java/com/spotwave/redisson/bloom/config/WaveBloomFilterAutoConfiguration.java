package com.spotwave.redisson.bloom.config;

import com.spotwave.redisson.bloom.core.BloomFilterRegistry;
import org.redisson.api.RedissonClient;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * Auto-configuration for SpotWave multi-business BloomFilterRegistry.
 */
@AutoConfiguration
@EnableConfigurationProperties(BloomFilterProperties.class)
@ConditionalOnProperty(prefix = "spotwave.bloom-filter", name = "enabled", havingValue = "true", matchIfMissing = true)
public class WaveBloomFilterAutoConfiguration {

    @Bean
    @ConditionalOnBean(RedissonClient.class)
    @ConditionalOnMissingBean
    public BloomFilterRegistry bloomFilterRegistry(RedissonClient redissonClient, BloomFilterProperties properties) {
        return new BloomFilterRegistry(redissonClient, properties);
    }
}
