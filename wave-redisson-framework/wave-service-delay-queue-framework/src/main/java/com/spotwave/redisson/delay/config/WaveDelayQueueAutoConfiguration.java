package com.spotwave.redisson.delay.config;

import com.spotwave.redisson.delay.core.ConsumerTask;
import com.spotwave.redisson.delay.core.DelayQueueContext;
import com.spotwave.redisson.delay.core.IsolationRegionSelector;
import org.redisson.api.RedissonClient;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

import java.util.List;

/**
 * Auto-configuration for SpotWave partitioned Redisson delay queue framework.
 */
@AutoConfiguration
@EnableConfigurationProperties(DelayQueueProperties.class)
@ConditionalOnProperty(prefix = "spotwave.delay-queue", name = "enabled", havingValue = "true", matchIfMissing = true)
public class WaveDelayQueueAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public IsolationRegionSelector isolationRegionSelector(DelayQueueProperties properties) {
        return new IsolationRegionSelector(properties.getIsolationRegionCount());
    }

    @Bean
    @ConditionalOnBean(RedissonClient.class)
    @ConditionalOnMissingBean
    public DelayQueueContext delayQueueContext(RedissonClient redissonClient,
                                               DelayQueueProperties properties,
                                               IsolationRegionSelector selector,
                                               List<ConsumerTask> consumerTasks) {
        return new DelayQueueContext(redissonClient, properties, selector, consumerTasks);
    }
}
