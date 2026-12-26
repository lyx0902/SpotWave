package com.spotwave.redis.ratelimit.extension;

import com.spotwave.redis.ratelimit.model.RateLimitEvent;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

/**
 * Micrometer listener emitting rate-limit decision metrics and seckill rate-limited counters.
 */
public class MetricsRateLimitEventListener implements RateLimitEventListener {

    private final MeterRegistry meterRegistry;

    public MetricsRateLimitEventListener(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    @Override
    public void onDecision(RateLimitEvent event) {
        if (meterRegistry == null || event == null) {
            return;
        }
        String scene = event.getScene() == null ? "default" : event.getScene();
        String dimension = event.getDimension() == null ? "UNKNOWN" : event.getDimension().name();
        Counter.builder("spotwave_rate_limit_decision_total")
                .description("SpotWave multi-dimensional rate limit decisions")
                .tag("scene", scene)
                .tag("dimension", dimension)
                .tag("allowed", String.valueOf(event.isAllowed()))
                .register(meterRegistry)
                .increment();
    }
}
