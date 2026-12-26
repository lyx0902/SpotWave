package com.spotwave.core.observability;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Controllable toggle for SpotWave custom Micrometer observability metrics.
 */
@Data
@Component
@ConfigurationProperties(prefix = "spotwave.observability")
public class SpotWaveObservabilityProperties {

    private boolean enabled = true;
}
