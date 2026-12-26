package com.spotwave.core.service;

import com.spotwave.common.enums.SeckillOrderOperate;
import com.spotwave.core.entity.RollbackFailureLog;
import com.spotwave.core.observability.SpotWaveMetrics;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Operational alerting service emitting Prometheus counters and structured escalation events
 * whenever seckill cache rollback fails or reconciliation detects critical discrepancies.
 */
@Slf4j
@Service
public class RollbackAlertService {

    private final Counter rollbackFailureCounter;
    private final Counter reconcileDiscrepancyCounter;
    private final List<String> recentAlerts = new CopyOnWriteArrayList<>();
    private SpotWaveMetrics spotWaveMetrics;

    @Autowired(required = false)
    public void setSpotWaveMetrics(SpotWaveMetrics spotWaveMetrics) {
        this.spotWaveMetrics = spotWaveMetrics;
    }

    public RollbackAlertService(ObjectProvider<MeterRegistry> meterRegistryProvider) {
        MeterRegistry registry = meterRegistryProvider.getIfAvailable();
        if (registry != null) {
            this.rollbackFailureCounter = Counter.builder("spotwave_seckill_rollback_failures_total")
                    .description("Total failed Redis seckill rollback attempts")
                    .register(registry);
            this.reconcileDiscrepancyCounter = Counter.builder("spotwave_reconcile_discrepancies_total")
                    .description("Total inventory discrepancies detected by reconciliation")
                    .register(registry);
        } else {
            this.rollbackFailureCounter = null;
            this.reconcileDiscrepancyCounter = null;
        }
    }

    public void notifyRollbackFailure(RollbackFailureLog failureLog, SeckillOrderOperate operate) {
        if (rollbackFailureCounter != null) {
            rollbackFailureCounter.increment();
        }
        if (spotWaveMetrics != null) {
            spotWaveMetrics.recordRollbackFailure(operate == null ? "UNKNOWN" : operate.name());
        }
        String alertMsg = String.format(
                "[SPOTWAVE-ALERT][ROLLBACK-FAIL] id=%s orderId=%s userId=%s voucherId=%s operate=%s traceId=%s reason=%s",
                failureLog.getId(), failureLog.getOrderId(), failureLog.getUserId(),
                failureLog.getVoucherId(), operate, failureLog.getTraceId(), failureLog.getReason()
        );
        appendAlert(alertMsg);
        log.error(alertMsg);
    }

    public void notifyReconcileDiscrepancy(Long voucherId, Long orderId, String summary) {
        if (reconcileDiscrepancyCounter != null) {
            reconcileDiscrepancyCounter.increment();
        }
        if (spotWaveMetrics != null) {
            spotWaveMetrics.recordReconcileMismatch("discrepancy");
        }
        String alertMsg = String.format(
                "[SPOTWAVE-ALERT][RECONCILE-DISCREPANCY] voucherId=%s orderId=%s detail=%s",
                voucherId, orderId, summary
        );
        appendAlert(alertMsg);
        log.warn(alertMsg);
    }

    public List<String> getRecentAlerts() {
        return Collections.unmodifiableList(recentAlerts);
    }

    private void appendAlert(String message) {
        recentAlerts.add(message);
        if (recentAlerts.size() > 200) {
            recentAlerts.remove(0);
        }
    }
}
