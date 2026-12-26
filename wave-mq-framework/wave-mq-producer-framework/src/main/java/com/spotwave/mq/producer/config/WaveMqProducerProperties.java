package com.spotwave.mq.producer.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Reliable Kafka producer configuration properties.
 */
@Data
@ConfigurationProperties(prefix = "spotwave.mq.producer")
public class WaveMqProducerProperties {

    private String acks = "all";
    private boolean enableIdempotence = true;
    private int maxRetryAttempts = 3;
    private long initialBackoffMs = 100L;
    private long maxBackoffMs = 2000L;
    private long sendTimeoutSeconds = 10L;
}
