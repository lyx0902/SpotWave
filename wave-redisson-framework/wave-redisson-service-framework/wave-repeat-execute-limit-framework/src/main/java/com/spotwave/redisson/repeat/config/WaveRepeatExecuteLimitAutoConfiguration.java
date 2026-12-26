package com.spotwave.redisson.repeat.config;

import com.spotwave.redis.core.RedisCache;
import com.spotwave.redisson.common.cache.LocalLockCache;
import com.spotwave.redisson.common.handle.LockInfoHandleFactory;
import com.spotwave.redisson.common.manager.ServiceLockManager;
import com.spotwave.redisson.repeat.aspect.RepeatExecuteLimitAspect;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

/**
 * Auto-configuration for SpotWave {@code @RepeatExecuteLimit}.
 */
@AutoConfiguration
public class WaveRepeatExecuteLimitAutoConfiguration {

    @Bean
    @ConditionalOnBean({ServiceLockManager.class, RedisCache.class})
    @ConditionalOnMissingBean
    public RepeatExecuteLimitAspect repeatExecuteLimitAspect(LocalLockCache localLockCache,
                                                             LockInfoHandleFactory lockInfoHandleFactory,
                                                             ServiceLockManager serviceLockManager,
                                                             RedisCache redisCache) {
        return new RepeatExecuteLimitAspect(localLockCache, lockInfoHandleFactory, serviceLockManager, redisCache);
    }
}
