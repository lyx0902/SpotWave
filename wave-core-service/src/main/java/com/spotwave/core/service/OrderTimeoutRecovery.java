package com.spotwave.core.service;

import com.spotwave.common.enums.OrderStatus;
import com.spotwave.core.config.OrderTimeoutProperties;
import com.spotwave.core.entity.VoucherOrder;
import com.spotwave.core.mapper.VoucherOrderMapper;
import com.spotwave.redisson.common.enums.LockType;
import com.spotwave.redisson.lock.core.ServiceLockTool;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/** Recover lost delay-queue deliveries from durable order state at startup and periodically. */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderTimeoutRecovery {
    private final VoucherOrderMapper mapper;
    private final VoucherOrderService orders;
    private final OrderTimeoutProperties properties;
    private final ObjectProvider<ServiceLockTool> locks;

    @Scheduled(initialDelay = 0, fixedDelayString = "${spotwave.order-timeout.recovery-delay-ms:60000}")
    public void recover() {
        if (!properties.isEnabled()) return;
        ServiceLockTool lock = locks.getIfAvailable();
        if (lock == null) {
            scan(); // The same per-order CAS protects standalone and concurrent consumers.
        } else {
            lock.executeVoid(LockType.REENTRANT, "order_timeout_recovery", new String[]{"global"}, this::scan);
        }
    }

    private void scan() {
        LocalDateTime cutoff = LocalDateTime.now().minusMinutes(Math.max(1L, properties.getTimeoutMinutes()));
        long after = 0;
        while (true) {
            List<VoucherOrder> page = mapper.overdue(OrderStatus.UNPAID.getCode(), cutoff, after);
            for (VoucherOrder order : page) {
                after = order.getId();
                try {
                    orders.closeTimeoutOrder(order.getId(), order.getUserId(), order.getVoucherId(),
                            "timeout-" + order.getId());
                } catch (RuntimeException ex) {
                    log.error("Timeout recovery failed for order {}, retrying next sweep", order.getId(), ex);
                }
            }
            if (page.size() < 100) return;
        }
    }
}
