package com.spotwave.core.service;

import com.alibaba.fastjson2.JSON;
import com.spotwave.common.enums.BaseCode;
import com.spotwave.common.enums.BusinessType;
import com.spotwave.common.enums.LogType;
import com.spotwave.common.enums.ReconciliationStatus;
import com.spotwave.common.enums.SeckillOrderOperate;
import com.spotwave.core.entity.SeckillVoucher;
import com.spotwave.common.enums.OrderStatus;
import com.spotwave.common.exception.BaseException;
import com.spotwave.common.util.DateUtils;
import com.spotwave.core.cache.SeckillVoucherLocalCache;
import com.spotwave.core.config.OrderTimeoutProperties;
import com.spotwave.core.delay.OrderTimeoutCloseConsumerTask;
import com.spotwave.core.entity.VoucherOrder;
import com.spotwave.core.entity.VoucherOrderRouter;
import com.spotwave.core.mapper.SeckillVoucherMapper;
import com.spotwave.core.mapper.VoucherMapper;
import com.spotwave.core.mapper.VoucherOrderMapper;
import com.spotwave.core.mq.producer.CacheInvalidateProducer;
import com.spotwave.core.mq.producer.SeckillOrderProducer;
import com.spotwave.idgen.core.SnowflakeIdGenerator;
import com.spotwave.parameter.dto.OrderTimeoutMessageDto;
import com.spotwave.parameter.dto.PaymentCallbackDto;
import com.spotwave.parameter.vo.OrderPaymentVo;
import com.spotwave.redis.core.RedisCache;
import com.spotwave.redis.ratelimit.core.RateLimitService;
import com.spotwave.redis.ratelimit.core.SeckillAccessTokenService;
import com.spotwave.redisson.lock.core.ServiceLockTool;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OrderStateMachineAndTimeoutTest {

    @Test
    void orderStatusFsmShouldEnforceLegalAndTerminalTransitions() {
        assertTrue(OrderStatus.UNPAID.canTransitionTo(OrderStatus.PAID));
        assertTrue(OrderStatus.UNPAID.canTransitionTo(OrderStatus.CANCELLED));
        assertTrue(OrderStatus.UNPAID.canTransitionTo(OrderStatus.TIMEOUT_CLOSED));
        assertFalse(OrderStatus.UNPAID.canTransitionTo(OrderStatus.REFUNDED));

        assertTrue(OrderStatus.PAID.canTransitionTo(OrderStatus.REFUNDED));
        assertFalse(OrderStatus.PAID.canTransitionTo(OrderStatus.TIMEOUT_CLOSED));

        assertFalse(OrderStatus.TIMEOUT_CLOSED.canTransitionTo(OrderStatus.PAID));
        assertFalse(OrderStatus.CANCELLED.canTransitionTo(OrderStatus.PAID));
        assertFalse(OrderStatus.REFUNDED.canTransitionTo(OrderStatus.PAID));
    }

    @Test
    @SuppressWarnings("unchecked")
    void paymentCallbackAndTimeoutCloseShouldPreventConcurrentConflictViaCas() {
        RedisCache redisCache = mock(RedisCache.class);
        VoucherOrderMapper orderMapper = mock(VoucherOrderMapper.class);
        SeckillVoucherMapper svMapper = mock(SeckillVoucherMapper.class);
        VoucherOrderRouterService routerService = mock(VoucherOrderRouterService.class);
        VoucherReconcileLogService reconcileLogService = mock(VoucherReconcileLogService.class);
        AutoIssueVoucherService autoIssueService = mock(AutoIssueVoucherService.class);

        VoucherOrder liveOrder = VoucherOrder.builder()
                .id(90001L).userId(1000L).voucherId(2001L)
                .status(OrderStatus.UNPAID.getCode())
                .build();

        VoucherOrderService service = new VoucherOrderService(
                redisCache,
                new SnowflakeIdGenerator(1L, 1L, 1704067200000L, 5L),
                mock(SeckillVoucherService.class),
                svMapper,
                mock(VoucherMapper.class),
                mock(UserInfoService.class),
                routerService,
                reconcileLogService,
                mock(RollbackFailureLogService.class),
                mock(RollbackAlertService.class),
                mock(ShopTopBuyerService.class),
                autoIssueService,
                mock(SeckillOrderProducer.class),
                mock(CacheInvalidateProducer.class),
                new SeckillVoucherLocalCache(),
                mock(ObjectProvider.class),
                mock(ObjectProvider.class),
                mock(ObjectProvider.class)
        ) {
            @Override
            protected VoucherOrder findShardedOrder(Long orderId, Long userId, Long voucherId) {
                return liveOrder;
            }
        };
        ReflectionTestUtils.setField(service, "baseMapper", orderMapper);
        service.setOrderTimeoutProperties(new OrderTimeoutProperties());

        when(routerService.findByOrderId(90001L)).thenReturn(
                VoucherOrderRouter.builder().orderId(90001L).userId(1000L).voucherId(2001L).build()
        );

        // 1. Invalid HMAC signature rejected
        PaymentCallbackDto badSig = PaymentCallbackDto.builder()
                .orderId(90001L).payType(2).payTradeNo("T-1").payAmount(9900L)
                .timestamp(DateUtils.currentEpochSecond()).nonce("n1").signature("tampered").build();
        BaseException sigEx = assertThrows(BaseException.class, () -> service.handlePaymentCallback(badSig));
        assertEquals(BaseCode.FORBIDDEN.getCode(), sigEx.getCode());

        // 2. CAS contention: payment wins (affected=1), timeout close loses (affected=0)
        AtomicBoolean casWon = new AtomicBoolean(false);
        when(orderMapper.casPayOrder(eq(90001L), eq(1000L), eq(2001L),
                eq(OrderStatus.UNPAID.getCode()), eq(OrderStatus.PAID.getCode()),
                anyInt(), anyString(), any(LocalDateTime.class)))
                .thenAnswer(inv -> casWon.compareAndSet(false, true) ? 1 : 0);
        when(orderMapper.casCloseOrder(eq(90001L), eq(1000L), eq(2001L),
                eq(OrderStatus.UNPAID.getCode()), eq(OrderStatus.TIMEOUT_CLOSED.getCode()),
                any(LocalDateTime.class)))
                .thenAnswer(inv -> casWon.compareAndSet(false, true) ? 1 : 0);

        PaymentCallbackDto valid = PaymentCallbackDto.builder()
                .orderId(90001L).payType(2).payTradeNo("T-90001").payAmount(9900L)
                .timestamp(DateUtils.currentEpochSecond()).nonce("n2").build();
        valid.setSignature(service.computePaymentSignature(valid));

        OrderPaymentVo paid = service.handlePaymentCallback(valid);
        assertEquals(OrderStatus.PAID.getCode(), paid.getStatus());
        assertFalse(paid.getIdempotentReplay());

        // Concurrent timeout close sees CAS affected=0 and MUST NOT restore stock
        boolean closed = service.closeTimeoutOrder(90001L, 1000L, 2001L, "trace-race");
        assertFalse(closed);
        verify(svMapper, never()).restoreStock(anyLong(), anyInt());

        // 3. Idempotent callback replay after order marked PAID
        liveOrder.setStatus(OrderStatus.PAID.getCode());
        liveOrder.setPayTradeNo("T-90001");
        OrderPaymentVo replay = service.handlePaymentCallback(valid);
        assertTrue(replay.getIdempotentReplay());
    }

    @Test
    @SuppressWarnings("unchecked")
    void timeoutConsumerShouldCloseUnpaidOrderRollbackLuaAndWakeSubscribers() {
        RedisCache redisCache = mock(RedisCache.class);
        when(redisCache.executeScript(any(RedisScript.class), anyList(), any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(1L, 0L, 1L, DateUtils.currentEpochSecond()));

        VoucherOrderMapper orderMapper = mock(VoucherOrderMapper.class);
        SeckillVoucherMapper svMapper = mock(SeckillVoucherMapper.class);
        VoucherReconcileLogService reconcileLogService = mock(VoucherReconcileLogService.class);
        AutoIssueVoucherService autoIssueService = mock(AutoIssueVoucherService.class);

        VoucherOrder unpaidOrder = VoucherOrder.builder()
                .id(90002L).userId(1001L).voucherId(2003L)
                .status(OrderStatus.UNPAID.getCode())
                .build();

        VoucherOrderService service = new VoucherOrderService(
                redisCache,
                new SnowflakeIdGenerator(1L, 2L, 1704067200000L, 5L),
                mock(SeckillVoucherService.class),
                svMapper,
                mock(VoucherMapper.class),
                mock(UserInfoService.class),
                mock(VoucherOrderRouterService.class),
                reconcileLogService,
                mock(RollbackFailureLogService.class),
                mock(RollbackAlertService.class),
                mock(ShopTopBuyerService.class),
                autoIssueService,
                mock(SeckillOrderProducer.class),
                mock(CacheInvalidateProducer.class),
                new SeckillVoucherLocalCache(),
                mock(ObjectProvider.class),
                mock(ObjectProvider.class),
                mock(ObjectProvider.class)
        ) {
            @Override
            protected VoucherOrder findShardedOrder(Long orderId, Long userId, Long voucherId) {
                return unpaidOrder;
            }
        };
        ReflectionTestUtils.setField(service, "baseMapper", orderMapper);
        OrderTimeoutProperties props = new OrderTimeoutProperties();
        service.setOrderTimeoutProperties(props);

        when(orderMapper.casCloseOrder(eq(90002L), eq(1001L), eq(2003L),
                eq(OrderStatus.UNPAID.getCode()), eq(OrderStatus.TIMEOUT_CLOSED.getCode()),
                any(LocalDateTime.class))).thenReturn(1);

        when(svMapper.restoreStock(2003L, 1)).thenReturn(1);
        when(svMapper.selectById(2003L)).thenReturn(SeckillVoucher.builder().stock(100).build());
        OrderTimeoutCloseConsumerTask task = new OrderTimeoutCloseConsumerTask(service, props);
        OrderTimeoutMessageDto payload = OrderTimeoutMessageDto.builder()
                .orderId(90002L).userId(1001L).voucherId(2003L).shopId(3L).traceId("tr-timeout")
                .createdAtEpochMs(System.currentTimeMillis()).build();
        task.execute(JSON.toJSONString(payload));

        verify(svMapper, times(1)).restoreStock(2003L, 1);
        verify(reconcileLogService).recordLog(eq(90002L), eq(1001L), eq(2003L), eq(""),
                eq(99), eq(1), eq(100), eq("tr-timeout"), eq(LogType.CANCEL_RESTORE),
                eq(BusinessType.ORDER_TIMEOUT), eq(ReconciliationStatus.MATCHED), anyString());
        verify(autoIssueService, times(1)).notifySubscribersOnStockAvailable(2003L, 1, "ORDER_TIMEOUT_CLOSE");
    }

    @Test
    void missingInventoryMustAbortBeforeRedisRestore() {
        var service = mock(VoucherOrderService.class, org.mockito.Mockito.CALLS_REAL_METHODS);
        var mapper = mock(VoucherOrderMapper.class);
        var stock = mock(SeckillVoucherMapper.class);
        ReflectionTestUtils.setField(service, "baseMapper", mapper);
        ReflectionTestUtils.setField(service, "seckillVoucherMapper", stock);
        org.mockito.Mockito.doReturn(VoucherOrder.builder().status(OrderStatus.UNPAID.getCode()).build())
                .when(service).findShardedOrder(7L, 1000L, 2001L);
        when(mapper.casCloseOrder(eq(7L), eq(1000L), eq(2001L), anyInt(), anyInt(), any())).thenReturn(1);
        when(stock.restoreStock(2001L, 1)).thenReturn(0);
        assertThrows(IllegalStateException.class, () -> service.closeTimeoutOrder(7L, 1000L, 2001L, "trace"));
        verify(service, never()).executeRollbackLua(anyLong(), anyLong(), anyLong(), anyString(), any());
    }

    @Test
    void redisCompensationLogsActualDeltaAndZeroForReplay() {
        var service = org.mockito.Mockito.mock(VoucherOrderService.class, org.mockito.Mockito.CALLS_REAL_METHODS);
        var logs = mock(VoucherReconcileLogService.class);
        ReflectionTestUtils.setField(service, "reconcileLogService", logs);
        ReflectionTestUtils.setField(service, "localCache", new SeckillVoucherLocalCache());
        var operation = SeckillOrderOperate.CANCEL_RESTORE;
        org.mockito.Mockito.doReturn(List.of(1L, 99L, 100L, 0L), List.of(1L, 100L, 100L, 0L))
                .when(service).executeRollbackLua(2001L, 1000L, 7L, "trace", operation);
        for (int before : List.of(99, 100)) {
            assertTrue(service.rollbackFailedSeckillOrder(7L, 1000L, 2001L, "trace", operation, "test"));
            verify(logs).recordLog(eq(7L), eq(1000L), eq(2001L), eq(""), eq(before), eq(100 - before),
                    eq(100), eq("trace"), eq(LogType.MANUAL_COMPENSATE), eq(BusinessType.RECONCILIATION),
                    eq(ReconciliationStatus.COMPENSATED), anyString());
        }
    }
}
