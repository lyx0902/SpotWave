package com.spotwave.redis.ratelimit.config;

import com.spotwave.redis.config.WaveRedisFrameworkAutoConfiguration;
import com.spotwave.redis.core.RedisCache;
import com.spotwave.redis.ratelimit.aspect.WaveRateLimitAspect;
import com.spotwave.redis.ratelimit.core.RateLimitAccessList;
import com.spotwave.redis.ratelimit.core.RateLimitService;
import com.spotwave.redis.ratelimit.core.SeckillAccessTokenService;
import com.spotwave.redis.ratelimit.extension.DefaultVipQuotaResolver;
import com.spotwave.redis.ratelimit.extension.DynamicThresholdProvider;
import com.spotwave.redis.ratelimit.extension.LoggingRateLimitEventListener;
import com.spotwave.redis.ratelimit.extension.MetricsRateLimitEventListener;
import com.spotwave.redis.ratelimit.extension.ProgressivePenaltyPolicy;
import com.spotwave.redis.ratelimit.extension.RateLimitEventListener;
import com.spotwave.redis.ratelimit.extension.RateLimitPenaltyPolicy;
import com.spotwave.redis.ratelimit.extension.VipQuotaResolver;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

import java.util.List;

/**
 * Spring Boot auto-configuration for SpotWave rate limiting and seckill access tokens.
 */
@AutoConfiguration(after = WaveRedisFrameworkAutoConfiguration.class)
@EnableConfigurationProperties(RateLimitProperties.class)
public class WaveRateLimitAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public VipQuotaResolver vipQuotaResolver() {
        return new DefaultVipQuotaResolver();
    }

    @Bean
    @ConditionalOnMissingBean
    public DynamicThresholdProvider dynamicThresholdProvider(RateLimitProperties properties) {
        return new DynamicThresholdProvider.Default(properties);
    }

    @Bean
    @ConditionalOnMissingBean
    public RateLimitAccessList rateLimitAccessList(RateLimitProperties properties,
                                                   ObjectProvider<RedisCache> redisCacheProvider) {
        return new RateLimitAccessList(properties, redisCacheProvider.getIfAvailable());
    }

    @Bean
    @ConditionalOnMissingBean(name = "loggingRateLimitEventListener")
    public RateLimitEventListener loggingRateLimitEventListener() {
        return new LoggingRateLimitEventListener();
    }

    @Bean
    @ConditionalOnBean(MeterRegistry.class)
    @ConditionalOnMissingBean(name = "metricsRateLimitEventListener")
    @ConditionalOnProperty(prefix = "spotwave.observability", name = "enabled", havingValue = "true", matchIfMissing = true)
    public RateLimitEventListener metricsRateLimitEventListener(MeterRegistry meterRegistry) {
        return new MetricsRateLimitEventListener(meterRegistry);
    }

    @Bean
    @ConditionalOnMissingBean
    public RateLimitPenaltyPolicy rateLimitPenaltyPolicy(RateLimitProperties properties,
                                                         RateLimitAccessList accessList,
                                                         ObjectProvider<RedisCache> redisCacheProvider) {
        return new ProgressivePenaltyPolicy(properties, accessList, redisCacheProvider.getIfAvailable());
    }

    @Bean
    @ConditionalOnBean(RedisCache.class)
    @ConditionalOnMissingBean
    public RateLimitService rateLimitService(RedisCache redisCache,
                                             RateLimitProperties properties,
                                             RateLimitAccessList accessList,
                                             VipQuotaResolver vipQuotaResolver,
                                             DynamicThresholdProvider dynamicThresholdProvider,
                                             List<RateLimitEventListener> listeners,
                                             RateLimitPenaltyPolicy penaltyPolicy) {
        return new RateLimitService(
                redisCache, properties, accessList, vipQuotaResolver,
                dynamicThresholdProvider, listeners, penaltyPolicy
        );
    }

    @Bean
    @ConditionalOnBean(RedisCache.class)
    @ConditionalOnMissingBean
    public SeckillAccessTokenService seckillAccessTokenService(RedisCache redisCache, RateLimitProperties properties) {
        return new SeckillAccessTokenService(redisCache, properties);
    }

    @Bean
    @ConditionalOnBean(RateLimitService.class)
    @ConditionalOnMissingBean
    public WaveRateLimitAspect waveRateLimitAspect(RateLimitService rateLimitService) {
        return new WaveRateLimitAspect(rateLimitService);
    }
}
