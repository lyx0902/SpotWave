package com.spotwave.core.service;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.spotwave.common.constant.LockConstants;
import com.spotwave.common.enums.OrderStatus;
import com.spotwave.common.enums.ReconciliationStatus;
import com.spotwave.common.enums.SeckillOrderOperate;
import com.spotwave.common.util.DateUtils;
import com.spotwave.core.entity.SeckillVoucher;
import com.spotwave.core.entity.VoucherOrder;
import com.spotwave.core.entity.VoucherOrderRouter;
import com.spotwave.core.mapper.SeckillVoucherMapper;
import com.spotwave.parameter.vo.ReconcileSummaryVo;
import com.spotwave.redis.core.RedisCache;
import com.spotwave.redis.core.RedisKeyBuild;
import com.spotwave.redis.core.RedisKeyManage;
import com.spotwave.redisson.common.enums.LockType;
import com.spotwave.redisson.lock.core.ServiceLockTool;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Scheduled reconciliation engine comparing Redis {@code traceLog} Hash records against
 * sharded {@code tb_voucher_order} and {@code tb_voucher_reconcile_log} tables, automatically detecting
 * and compensating one-sided Redis deductions, missing orders, and unrestored cancellations.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReconciliationTaskService {

    /**
     * Grace period (seconds) allowing in-flight Kafka order messages to finish persisting before treating as missing.
     */
    private static final long IN_FLIGHT_GRACE_SECONDS = 30L;

    private final RedisCache redisCache;
    private final SeckillVoucherMapper seckillVoucherMapper;
    private final VoucherOrderService voucherOrderService;
    private final VoucherOrderRouterService orderRouterService;
    private final VoucherReconcileLogService reconcileLogService;
    private final RollbackAlertService alertService;
    private final ObjectProvider<ServiceLockTool> serviceLockToolProvider;
    private RollbackFailureLogService rollbackFailureLogService;

    @Autowired(required = false)
    public void setRollbackFailureLogService(RollbackFailureLogService rollbackFailureLogService) {
        this.rollbackFailureLogService = rollbackFailureLogService;
    }

    @Scheduled(fixedDelayString = "${spotwave.ops.reconcile-fixed-delay-ms:60000}")
    public void scheduledReconcile() {
        ServiceLockTool lockTool = serviceLockToolProvider.getIfAvailable();
        try {
            if (lockTool != null) {
                lockTool.executeVoid(LockType.REENTRANT, LockConstants.RECONCILIATION_JOB,
                        new String[]{"global"}, () -> reconcileAllActiveVouchers(IN_FLIGHT_GRACE_SECONDS));
            } else {
                reconcileAllActiveVouchers(IN_FLIGHT_GRACE_SECONDS);
            }
        } catch (Exception ex) {
            log.warn("Scheduled reconciliation cycle skipped or encountered error: {}", ex.getMessage());
        }
    }

    public ReconcileSummaryVo reconcileAllActiveVouchers(long graceSeconds) {
        List<SeckillVoucher> vouchers = seckillVoucherMapper.selectList(null);
        int scanned = 0;
        int matched = 0;
        int compensated = 0;
        int manualRequired = 0;
        List<String> details = new ArrayList<>();

        for (SeckillVoucher sv : vouchers) {
            ReconcileSummaryVo sub = reconcileSingleVoucher(sv.getVoucherId(), graceSeconds);
            scanned += sub.getScannedCount();
            matched += sub.getMatchedCount();
            compensated += sub.getCompensatedCount();
            manualRequired += sub.getManualRequiredCount();
            details.addAll(sub.getDetails());
        }

        return ReconcileSummaryVo.builder()
                .scannedCount(scanned)
                .matchedCount(matched)
                .compensatedCount(compensated)
                .manualRequiredCount(manualRequired)
                .details(details)
                .build();
    }

    public ReconcileSummaryVo reconcileSingleVoucher(Long voucherId, long graceSeconds) {
        RedisKeyBuild traceKey = RedisKeyBuild.createRedisKey(RedisKeyManage.SECKILL_TRACE_LOG, voucherId);
        Map<Object, Object> entries = redisCache.hEntries(traceKey);
        int scanned = 0;
        int matched = 0;
        int compensated = 0;
        int manualRequired = 0;
        List<String> details = new ArrayList<>();

        if (entries == null || entries.isEmpty()) {
            return ReconcileSummaryVo.builder()
                    .scannedCount(0).matchedCount(0).compensatedCount(0).manualRequiredCount(0).details(details).build();
        }

        long nowSec = DateUtils.currentEpochSecond();
        for (Map.Entry<Object, Object> entry : entries.entrySet()) {
            String field = String.valueOf(entry.getKey());
            // Only audit primary deduction records (suffix ":rollback" / ":cancel" are paired counter-entries)
            if (field.contains(":")) {
                continue;
            }
            scanned++;
            JSONObject trace;
            try {
                trace = JSON.parseObject(String.valueOf(entry.getValue()));
            } catch (Exception parseEx) {
                manualRequired++;
                log.warn("Corrupted traceLog JSON skipped during reconciliation: voucherId={}, field={}: {}",
                        voucherId, field, parseEx.getMessage());
                details.add("Corrupted trace JSON skipped for voucherId=" + voucherId + ", field=" + field);
                continue;
            }
            if (trace == null) {
                continue;
            }
            Long orderId = trace.getLong("orderId");
            Long userId = trace.getLong("userId");
            if (orderId == null || userId == null) {
                manualRequired++;
                details.add("Incomplete trace, skipped compensation for voucherId=" + voucherId);
                continue;
            }
            String traceId = trace.getString("traceId");
            long ts = trace.getLongValue("ts");

            boolean hasRollbackTrace = entries.containsKey(orderId + ":rollback");
            boolean hasCancelTrace = entries.containsKey(orderId + ":cancel");

            VoucherOrderRouter router = orderRouterService.findByOrderId(orderId);
            VoucherOrder dbOrder = null;
            if (router != null) {
                dbOrder = voucherOrderService.lambdaQuery()
                        .eq(VoucherOrder::getId, orderId)
                        .eq(VoucherOrder::getUserId, router.getUserId())
                        .eq(VoucherOrder::getVoucherId, router.getVoucherId())
                        .one();
            }

            if (dbOrder == null) {
                if (hasRollbackTrace) {
                    matched++;
                    continue;
                }
                if (nowSec - ts < graceSeconds) {
                    details.add("orderId=" + orderId + " in-flight within grace window, deferred");
                    continue;
                }
                // Discrepancy Type A: One-sided Redis deduction (missing DB order & no rollback trace)
                boolean userHasOtherActive = voucherOrderService.hasActiveOrder(userId, voucherId);
                SeckillOrderOperate operate = userHasOtherActive
                        ? SeckillOrderOperate.ROLLBACK_STOCK_ONLY
                        : SeckillOrderOperate.ROLLBACK_STOCK_AND_USER;
                alertService.notifyReconcileDiscrepancy(voucherId, orderId,
                        "One-sided Redis deduction detected without DB order; executing auto rollback compensation (" + operate + ")");
                boolean ok = voucherOrderService.rollbackFailedSeckillOrder(
                        orderId, userId, voucherId, traceId,
                        operate,
                        "Reconciliation auto-compensation for missing DB order"
                );
                if (ok) {
                    if (rollbackFailureLogService != null) {
                        rollbackFailureLogService.markCompensatedByOrderId(orderId);
                    }
                    compensated++;
                    details.add("orderId=" + orderId + " compensated missing DB order via Redis rollback");
                } else {
                    manualRequired++;
                    details.add("orderId=" + orderId + " rollback failed, escalated to manual intervention");
                }
            } else if (!hasCancelTrace && (OrderStatus.CANCELLED.getCode().equals(dbOrder.getStatus())
                    || OrderStatus.TIMEOUT_CLOSED.getCode().equals(dbOrder.getStatus())
                    || OrderStatus.REFUNDED.getCode().equals(dbOrder.getStatus()))) {
                // Discrepancy Type B: Cancelled DB order missing Redis restore trace
                alertService.notifyReconcileDiscrepancy(voucherId, orderId,
                        "Cancelled DB order missing Redis restore trace; compensating via CANCEL_RESTORE");
                boolean ok = voucherOrderService.rollbackFailedSeckillOrder(
                        orderId, userId, voucherId, traceId,
                        SeckillOrderOperate.CANCEL_RESTORE,
                        "Reconciliation auto-restore for cancelled order"
                );
                if (ok) {
                    markOrderStatus(dbOrder, ReconciliationStatus.COMPENSATED);
                    if (rollbackFailureLogService != null) {
                        rollbackFailureLogService.markCompensatedByOrderId(orderId);
                    }
                    // rollbackFailedSeckillOrder already recorded the Lua result once.
                    compensated++;
                    details.add("orderId=" + orderId + " compensated unrestored cancellation");
                } else {
                    markOrderStatus(dbOrder, ReconciliationStatus.MANUAL_REQUIRED);
                    manualRequired++;
                    details.add("orderId=" + orderId + " cancel restore failed, manual intervention required");
                }
            } else if ((OrderStatus.UNPAID.getCode().equals(dbOrder.getStatus())
                    || OrderStatus.PAID.getCode().equals(dbOrder.getStatus())
                    || OrderStatus.VERIFIED.getCode().equals(dbOrder.getStatus()))
                    && (hasRollbackTrace || hasCancelTrace)) {
                // Discrepancy Type C: Active DB order exists alongside a Redis rollback/cancel trace (split-brain)
                alertService.notifyReconcileDiscrepancy(voucherId, orderId,
                        "Split-brain detected: active DB order exists alongside Redis rollback/cancel trace");
                markOrderStatus(dbOrder, ReconciliationStatus.DISCREPANCY_DETECTED);
                manualRequired++;
                details.add("orderId=" + orderId + " active DB order conflicts with Redis rollback/cancel trace");
            } else {
                // Matched state: advance PENDING order & reconcile logs to MATCHED
                if (ReconciliationStatus.PENDING.getCode().equals(dbOrder.getReconciliationStatus())) {
                    markOrderStatus(dbOrder, ReconciliationStatus.MATCHED);
                    reconcileLogService.markOrderReconciled(orderId, ReconciliationStatus.MATCHED);
                }
                matched++;
            }
        }

        return ReconcileSummaryVo.builder()
                .scannedCount(scanned)
                .matchedCount(matched)
                .compensatedCount(compensated)
                .manualRequiredCount(manualRequired)
                .details(details)
                .build();
    }

    private void markOrderStatus(VoucherOrder order, ReconciliationStatus status) {
        voucherOrderService.lambdaUpdate()
                .set(VoucherOrder::getReconciliationStatus, status.getCode())
                .set(VoucherOrder::getUpdateTime, LocalDateTime.now())
                .eq(VoucherOrder::getId, order.getId())
                .eq(VoucherOrder::getUserId, order.getUserId())
                .eq(VoucherOrder::getVoucherId, order.getVoucherId())
                .update();
    }
}
