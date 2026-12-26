package com.spotwave.redisson.delay.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties for SpotWave partition-isolated Redisson delay queues.
 */
@Data
@ConfigurationProperties(prefix = "spotwave.delay-queue")
public class DelayQueueProperties {

    private boolean enabled = true;
    private String keyPrefix = "spotwave:delay_queue:";
    private int isolationRegionCount = 4;
    private int corePoolSize = 4;
    private int maxPoolSize = 16;
    private long keepAliveSeconds = 60L;
    private long pollTimeoutMillis = 500L;
}
