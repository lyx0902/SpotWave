package com.spotwave.idgen.config;

import com.spotwave.idgen.core.SnowflakeIdGenerator;
import com.spotwave.idgen.handler.WorkAndDataCenterIdHandler;
import com.spotwave.idgen.model.WorkDataCenterId;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Spring Boot auto-configuration for SpotWave Snowflake ID generator.
 */
@AutoConfiguration(after = RedisAutoConfiguration.class)
@EnableConfigurationProperties(IdGeneratorProperties.class)
@ConditionalOnProperty(prefix = "spotwave.id-generator", name = "enabled", havingValue = "true", matchIfMissing = true)
public class IdGeneratorAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public WorkAndDataCenterIdHandler workAndDataCenterIdHandler(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            IdGeneratorProperties properties) {
        return new WorkAndDataCenterIdHandler(redisTemplateProvider.getIfAvailable(), properties);
    }

    @Bean
    @ConditionalOnMissingBean
    public SnowflakeIdGenerator snowflakeIdGenerator(
            WorkAndDataCenterIdHandler handler,
            IdGeneratorProperties properties) {
        WorkDataCenterId coordinates = handler.allocate();
        return new SnowflakeIdGenerator(
                coordinates.getDatacenterId(),
                coordinates.getWorkerId(),
                properties.getEpoch(),
                properties.getMaxBackwardMs()
        );
    }
}
