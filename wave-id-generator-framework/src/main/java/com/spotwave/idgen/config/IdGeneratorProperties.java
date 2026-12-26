package com.spotwave.idgen.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties for SpotWave distributed Snowflake ID generator.
 */
@Data
@ConfigurationProperties(prefix = "spotwave.id-generator")
public class IdGeneratorProperties {

    private boolean enabled = true;

    /**
     * Custom epoch timestamp in milliseconds (default: 2024-01-01T00:00:00Z).
     */
    private long epoch = 1704067200000L;

    /**
     * Maximum tolerated clock backward drift in milliseconds before failing fast.
     */
    private long maxBackwardMs = 5L;

    /**
     * Whether to allocate workerId/datacenterId atomically via Redis Lua script.
     */
    private boolean redisAllocationEnabled = true;

    /**
     * Redis hash key used by workAndDataCenterId.lua.
     */
    private String redisSlotKey = "spotwave:id_gen:snowflake_slot";

    /**
     * Optional manual overrides (used when >= 0).
     */
    private long manualDatacenterId = -1L;
    private long manualWorkerId = -1L;
}
