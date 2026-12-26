package com.spotwave.ai.config;

import com.spotwave.ai.audit.AiAuditAspect;
import com.spotwave.ai.client.OpenAiCompatibleLlmClient;
import com.spotwave.ai.memory.RedisConversationMemory;
import com.spotwave.ai.rag.BlogRagService;
import com.spotwave.ai.service.SpotWaveAiAssistantService;
import com.spotwave.ai.spi.SpotWaveAiDataProvider;
import com.spotwave.ai.tool.AiToolRegistry;
import com.spotwave.redis.config.WaveRedisFrameworkAutoConfiguration;
import com.spotwave.redis.core.RedisCache;
import com.spotwave.redis.ratelimit.config.WaveRateLimitAutoConfiguration;
import com.spotwave.redis.ratelimit.core.RateLimitService;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * Spring Boot auto-configuration for SpotWave AI assistant module (U6).
 */
@AutoConfiguration(after = {WaveRedisFrameworkAutoConfiguration.class, WaveRateLimitAutoConfiguration.class})
@EnableConfigurationProperties(WaveAiProperties.class)
public class WaveAiAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public OpenAiCompatibleLlmClient openAiCompatibleLlmClient(WaveAiProperties properties) {
        return new OpenAiCompatibleLlmClient(properties);
    }

    @Bean
    @ConditionalOnMissingBean
    public AiToolRegistry aiToolRegistry(ObjectProvider<SpotWaveAiDataProvider> provider) {
        return new AiToolRegistry(provider.getIfAvailable());
    }

    @Bean
    @ConditionalOnMissingBean
    public BlogRagService blogRagService(OpenAiCompatibleLlmClient llmClient,
                                         ObjectProvider<SpotWaveAiDataProvider> provider,
                                         ObjectProvider<RedisCache> redisCacheProvider) {
        return new BlogRagService(llmClient, provider.getIfAvailable(), redisCacheProvider.getIfAvailable());
    }

    @Bean
    @ConditionalOnMissingBean
    public RedisConversationMemory redisConversationMemory(ObjectProvider<RedisCache> redisCacheProvider,
                                                           WaveAiProperties properties) {
        return new RedisConversationMemory(redisCacheProvider.getIfAvailable(), properties);
    }

    @Bean
    @ConditionalOnMissingBean
    public AiAuditAspect aiAuditAspect(ObjectProvider<MeterRegistry> meterRegistryProvider) {
        return new AiAuditAspect(meterRegistryProvider.getIfAvailable());
    }

    @Bean
    @ConditionalOnMissingBean
    public SpotWaveAiAssistantService spotWaveAiAssistantService(
            WaveAiProperties properties,
            OpenAiCompatibleLlmClient llmClient,
            AiToolRegistry toolRegistry,
            BlogRagService blogRagService,
            RedisConversationMemory conversationMemory,
            ObjectProvider<RateLimitService> rateLimitServiceProvider,
            ObjectProvider<SpotWaveAiDataProvider> dataProvider) {
        return new SpotWaveAiAssistantService(
                properties, llmClient, toolRegistry, blogRagService, conversationMemory,
                rateLimitServiceProvider.getIfAvailable(), dataProvider.getIfAvailable()
        );
    }
}
