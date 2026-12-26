package com.spotwave.redisson.lock.config;

import com.spotwave.redisson.common.cache.LocalLockCache;
import com.spotwave.redisson.common.config.WaveRedissonCommonAutoConfiguration;
import com.spotwave.redisson.common.handle.LockInfoHandleFactory;
import com.spotwave.redisson.common.manager.ServiceLockManager;
import com.spotwave.redisson.lock.aspect.ServiceLockAspect;
import com.spotwave.redisson.lock.core.ServiceLockTool;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

/**
 * Auto-configuration for SpotWave {@code @ServiceLock} and {@code ServiceLockTool}.
 */
@AutoConfiguration(after = WaveRedissonCommonAutoConfiguration.class)
public class WaveServiceLockAutoConfiguration {

    @Bean
    @ConditionalOnBean(ServiceLockManager.class)
    @ConditionalOnMissingBean
    public ServiceLockTool serviceLockTool(LockInfoHandleFactory lockInfoHandleFactory,
                                           ServiceLockManager serviceLockManager,
                                           LocalLockCache localLockCache) {
        return new ServiceLockTool(lockInfoHandleFactory, serviceLockManager, localLockCache);
    }

    @Bean
    @ConditionalOnBean(ServiceLockTool.class)
    @ConditionalOnMissingBean
    public ServiceLockAspect serviceLockAspect(LockInfoHandleFactory lockInfoHandleFactory,
                                               ServiceLockTool serviceLockTool) {
        return new ServiceLockAspect(lockInfoHandleFactory, serviceLockTool);
    }
}
