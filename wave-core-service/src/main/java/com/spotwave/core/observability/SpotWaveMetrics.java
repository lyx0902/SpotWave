package com.spotwave.core.observability;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Centralized Micrometer metrics facade for SpotWave seckill, multi-level cache, reconciliation, and rollbacks.
 */
@Component
public class SpotWaveMetrics {

    public static final String SECKILL_REQUEST_TOTAL = "spotwave_seckill_request_total";
    public static final String CACHE_ACCESS_TOTAL = "spotwave_cache_access_total";
    public static final String RECONCILE_MISMATCH_TOTAL = "spotwave_reconcile_mismatch_total";
    public static final String ROLLBACK_FAILURE_TOTAL = "spotwave_rollback_failure_total";

    private final MeterRegistry meterRegistry;
    private final SpotWaveObservabilityProperties properties;

    @Autowired
    public SpotWaveMetrics(ObjectProvider<MeterRegistry> meterRegistryProvider,
                           SpotWaveObservabilityProperties properties) {
        this(meterRegistryProvider == null ? null : meterRegistryProvider.getIfAvailable(), properties);
    }

    public SpotWaveMetrics(MeterRegistry meterRegistry, SpotWaveObservabilityProperties properties) {
        this.meterRegistry = meterRegistry;
        this.properties = properties == null ? new SpotWaveObservabilityProperties() : properties;
    }

    public boolean isActive() {
        return properties.isEnabled() && meterRegistry != null;
    }

    /**
     * Records seckill request result: success, sold_out, repeat, rate_limited, token_invalid.
     */
    public void recordSeckillRequest(String result) {
        if (!isActive()) {
            return;
        }
        Counter.builder(SECKILL_REQUEST_TOTAL)
                .description("SpotWave seckill request outcomes")
                .tag("result", result == null ? "unknown" : result)
                .register(meterRegistry)
                .increment();
    }

    /**
     * Records multi-level cache access layer: l1_caffeine, l2_redis, bloom_reject, db_fallback.
     */
    public void recordCacheAccess(String layer) {
        if (!isActive()) {
            return;
        }
        Counter.builder(CACHE_ACCESS_TOTAL)
                .description("SpotWave multi-level cache accesses by layer")
                .tag("layer", layer == null ? "unknown" : layer)
                .register(meterRegistry)
                .increment();
    }

    public void recordReconcileMismatch(String type) {
        if (!isActive()) {
            return;
        }
        Counter.builder(RECONCILE_MISMATCH_TOTAL)
                .description("SpotWave inventory reconciliation mismatches")
                .tag("type", type == null ? "discrepancy" : type)
                .register(meterRegistry)
                .increment();
    }

    public void recordRollbackFailure(String operate) {
        if (!isActive()) {
            return;
        }
        Counter.builder(ROLLBACK_FAILURE_TOTAL)
                .description("SpotWave failed Redis seckill rollback attempts")
                .tag("operate", operate == null ? "unknown" : operate)
                .register(meterRegistry)
                .increment();
    }
}
