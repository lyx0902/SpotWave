package com.spotwave.mq.consumer.config;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

/**
 * Auto-configuration enabling {@link WaveMqConsumerProperties}.
 */
@AutoConfiguration
@EnableConfigurationProperties(WaveMqConsumerProperties.class)
public class WaveMqConsumerAutoConfiguration {
}
