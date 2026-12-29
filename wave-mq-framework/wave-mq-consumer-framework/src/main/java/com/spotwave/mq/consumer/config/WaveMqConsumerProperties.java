package com.spotwave.mq.consumer.config;

import com.spotwave.mq.common.constant.MqConstants;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Idempotent Kafka consumer retry and DLQ properties.
 */
@Data
@ConfigurationProperties(prefix = "spotwave.mq.consumer")
public class WaveMqConsumerProperties {

    private long dedupTtlSeconds = MqConstants.DEFAULT_DEDUP_TTL_SECONDS;
    private long processingLeaseSeconds = 60L;
    private long dlqSendTimeoutSeconds = 10L;
    private int maxConsumeRetries = MqConstants.DEFAULT_MAX_RETRIES;
    private long initialRetryBackoffMs = MqConstants.DEFAULT_INITIAL_BACKOFF_MS;
    private long maxRetryBackoffMs = 2000L;
    private String dlqSuffix = MqConstants.DLQ_SUFFIX;
}
