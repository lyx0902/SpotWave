package com.spotwave.mq.producer.config;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

/**
 * Auto-configuration enabling {@link WaveMqProducerProperties}.
 */
@AutoConfiguration
@EnableConfigurationProperties(WaveMqProducerProperties.class)
public class WaveMqProducerAutoConfiguration {
}
