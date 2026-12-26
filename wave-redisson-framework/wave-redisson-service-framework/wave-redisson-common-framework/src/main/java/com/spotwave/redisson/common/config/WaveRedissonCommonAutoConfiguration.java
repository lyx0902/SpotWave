package com.spotwave.redisson.common.config;

import com.spotwave.redisson.common.cache.LocalLockCache;
import com.spotwave.redisson.common.handle.LockInfoHandleFactory;
import com.spotwave.redisson.common.manager.ServiceLockManager;
import org.redisson.api.RedissonClient;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

/**
 * Auto-configuration for SpotWave Redisson common primitives.
 */
@AutoConfiguration
public class WaveRedissonCommonAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public LocalLockCache localLockCache() {
        return new LocalLockCache();
    }

    @Bean
    @ConditionalOnMissingBean
    public LockInfoHandleFactory lockInfoHandleFactory() {
        return new LockInfoHandleFactory();
    }

    @Bean
    @ConditionalOnBean(RedissonClient.class)
    @ConditionalOnMissingBean
    public ServiceLockManager serviceLockManager(RedissonClient redissonClient) {
        return new ServiceLockManager(redissonClient);
    }
}
