package com.spotwave.core.canal;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Controllable properties for Canal Binlog asynchronous cache synchronization (U4).
 */
@Data
@Component
@ConfigurationProperties(prefix = "spotwave.canal-sync")
public class CanalSyncProperties {

    private boolean enabled = true;
    private String topic = "spotwave-canal-binlog";
    private String openrestyEvictUrl = "http://127.0.0.1:8080/internal/cache/evict";
    private String openrestyEvictToken = "spotwave-internal-evict-2026";
    private boolean openrestyEvictEnabled = false;
}
