package com.spotwave.core.service;

import com.spotwave.common.enums.BaseCode;
import com.spotwave.common.enums.OrderStatus;
import com.spotwave.common.enums.SeckillOrderOperate;
import com.spotwave.common.exception.BaseException;
import com.spotwave.common.util.DateUtils;
import com.spotwave.core.cache.SeckillVoucherCacheValue;
import com.spotwave.core.cache.SeckillVoucherLocalCache;
import com.spotwave.core.config.OrderTimeoutProperties;
import com.spotwave.core.entity.Voucher;
import com.spotwave.core.entity.VoucherOrder;
import com.spotwave.core.entity.VoucherOrderRouter;
import com.spotwave.core.mapper.SeckillVoucherMapper;
import com.spotwave.core.mapper.VoucherMapper;
import com.spotwave.core.mapper.VoucherOrderMapper;
import com.spotwave.core.mq.consumer.SeckillOrderDlqConsumer;
import com.spotwave.core.mq.message.SeckillOrderMessage;
import com.spotwave.core.mq.producer.CacheInvalidateProducer;
import com.spotwave.core.mq.producer.SeckillOrderProducer;
import com.spotwave.idgen.core.SnowflakeIdGenerator;
import com.spotwave.mq.common.codec.MessageJsonCodec;
import com.spotwave.mq.common.constant.MqConstants;
import com.spotwave.mq.common.message.MessageExtend;
import com.spotwave.parameter.dto.PaymentCallbackDto;
import com.spotwave.parameter.dto.SeckillOrderDto;
import com.spotwave.parameter.vo.ReconcileSummaryVo;
import com.spotwave.redis.core.RedisCache;
import com.spotwave.redis.ratelimit.core.RateLimitService;
import com.spotwave.redis.ratelimit.core.SeckillAccessTokenService;
import com.spotwave.redisson.lock.core.ServiceLockTool;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Phase 1 consistency hardening regression tests (P0-1~P0-6, P0-8, P1-1~P1-2).
 */
@SuppressWarnings("unchecked")
class Phase1ConsistencyHardeningTest {

    @Test
    void seckillShouldRejectInjectedTraceIdAndCheckEligibilityBeforeTokenIssue() {
        RedisCache redisCache = mock(RedisCache.class);
        SeckillVoucherService svService = mock(SeckillVoucherService.class);
        UserInfoService userInfoService = mock(UserInfoService.class);
        SeckillAccessTokenService tokenService = mock(SeckillAccessTokenService.class);
        ObjectProvider<SeckillAccessTokenService> tokenProvider = mock(ObjectProvider.class);
        when(tokenProvider.getIfAvailable()).thenReturn(tokenService);

        VoucherOrderService orderService = new VoucherOrderService(
                redisCache,
                new SnowflakeIdGenerator(1L, 1L, 1704067200000L, 5L),
                svService,
                mock(SeckillVoucherMapper.class),
                mock(VoucherMapper.class),
                userInfoService,
                mock(VoucherOrderRouterService.class),
                mock(VoucherReconcileLogService.class),
                mock(RollbackFailureLogService.class),
                mock(RollbackAlertService.class),
                mock(ShopTopBuyerService.class),
                mock(AutoIssueVoucherService.class),
                mock(SeckillOrderProducer.class),
                mock(CacheInvalidateProducer.class),
                new SeckillVoucherLocalCache(),
                mock(ObjectProvider.class),
                tokenProvider,
                mock(ObjectProvider.class)
        );

        // 1. Reject traceId containing JSON injection quotes
        BaseException traceEx = assertThrows(BaseException.class, () -> orderService.seckillVoucher(
                1000L,
                SeckillOrderDto.builder().voucherId(2002L).traceId("abc\",\"orderId\":\"999").build()
        ));
        assertEquals(BaseCode.PARAMETER_ERROR.getCode(), traceEx.getCode());
        verify(tokenService, never()).issueToken(anyLong(), anyLong());

        // 2. Reject ineligible member level BEFORE issuing/consuming access token quota
        SeckillVoucherCacheValue vipMeta = SeckillVoucherCacheValue.builder()
                .voucherId(2002L).status(1).minLevel(3)
                .beginTime(LocalDateTime.now().minusMinutes(5))
                .endTime(LocalDateTime.now().plusHours(1))
                .build();
        when(userInfoService.getMemberLevel(1003L)).thenReturn(0);
        when(svService.loadVoucherMeta(2002L)).thenReturn(vipMeta);
        doThrow(new BaseException(BaseCode.USER_LEVEL_NOT_ELIGIBLE))
                .when(svService).verifyMemberLevelEligibility(vipMeta, 0);

        BaseException levelEx = assertThrows(BaseException.class, () -> orderService.seckillVoucher(
                1003L,
                SeckillOrderDto.builder().voucherId(2002L).build()
        ));
        assertEquals(BaseCode.USER_LEVEL_NOT_ELIGIBLE.getCode(), levelEx.getCode());
        verify(tokenService, never()).issueToken(anyLong(), anyLong());
        verify(tokenService, never()).verifyAndConsume(anyLong(), anyLong(), anyString());
    }

    @Test
    void createShardedOrderShouldAbortWhenRollbackTombstoneExists() {
        RedisCache redisCache = mock(RedisCache.class);
        SeckillVoucherMapper svMapper = mock(SeckillVoucherMapper.class);
        VoucherOrderRouterService routerService = mock(VoucherOrderRouterService.class);

        when(routerService.findByOrderId(88001L)).thenReturn(null);
        when(redisCache.hGet(any(), eq("88001:rollback"))).thenReturn("{\"orderId\":\"88001\"}");

        VoucherOrderService orderService = new VoucherOrderService(
                redisCache,
                new SnowflakeIdGenerator(1L, 1L, 1704067200000L, 5L),
                mock(SeckillVoucherService.class),
                svMapper,
                mock(VoucherMapper.class),
                mock(UserInfoService.class),
                routerService,
                mock(VoucherReconcileLogService.class),
                mock(RollbackFailureLogService.class),
                mock(RollbackAlertService.class),
                mock(ShopTopBuyerService.class),
                mock(AutoIssueVoucherService.class),
                mock(SeckillOrderProducer.class),
                mock(CacheInvalidateProducer.class),
                new SeckillVoucherLocalCache(),
                mock(ObjectProvider.class),
                mock(ObjectProvider.class),
                mock(ObjectProvider.class)
        );

        SeckillOrderMessage body = SeckillOrderMessage.builder()
                .orderId(88001L).userId(1000L).voucherId(2001L).traceId("tr-88001").build();
        orderService.createShardedOrderFromMessage(MessageExtend.of(MqConstants.TOPIC_SECKILL_ORDER, "88001", body));

        verify(svMapper, never()).deductStock(anyLong());
        verify(routerService, never()).createRoute(anyLong(), anyLong(), anyLong());
    }

    @Test
    void reconciliationShouldSurviveCorruptedJsonAndKeepActiveUserSetIntact() {
        RedisCache redisCache = mock(RedisCache.class);
        SeckillVoucherMapper svMapper = mock(SeckillVoucherMapper.class);
        VoucherOrderService orderService = mock(VoucherOrderService.class);
        VoucherOrderRouterService routerService = mock(VoucherOrderRouterService.class);
        VoucherReconcileLogService reconcileLogService = mock(VoucherReconcileLogService.class);
        RollbackFailureLogService failureLogService = mock(RollbackFailureLogService.class);
        RollbackAlertService alertService = new RollbackAlertService(mock(ObjectProvider.class));

        long oldTs = Instant.now().getEpochSecond() - 120L;
        Map<Object, Object> traces = new LinkedHashMap<>();
        traces.put("bad-order", "{not-valid-json");
        traces.put("77778", "{\"orderId\":\"77778\",\"userId\":\"1001\",\"voucherId\":\"2001\",\"traceId\":\"tr-2\",\"ts\":" + oldTs + "}");

        when(redisCache.hEntries(any())).thenReturn(traces);
        when(routerService.findByOrderId(77778L)).thenReturn(null);
        // User 1001 already has ANOTHER active order for voucher 2001 -> must use ROLLBACK_STOCK_ONLY!
        when(orderService.hasActiveOrder(1001L, 2001L)).thenReturn(true);
        when(orderService.rollbackFailedSeckillOrder(eq(77778L), eq(1001L), eq(2001L), eq("tr-2"),
                eq(SeckillOrderOperate.ROLLBACK_STOCK_ONLY), anyString())).thenReturn(true);

        ReconciliationTaskService taskService = new ReconciliationTaskService(
                redisCache, svMapper, orderService, routerService, reconcileLogService, alertService, mock(ObjectProvider.class)
        );
        taskService.setRollbackFailureLogService(failureLogService);

        ReconcileSummaryVo summary = taskService.reconcileSingleVoucher(2001L, 30L);
        assertEquals(2, summary.getScannedCount());
        assertEquals(1, summary.getManualRequiredCount());
        assertEquals(1, summary.getCompensatedCount());
        verify(failureLogService).markCompensatedByOrderId(77778L);
    }

    @Test
    void dlqConsumerShouldNotDoubleRollbackWhenRollbackTraceExists() {
        VoucherOrderService orderService = mock(VoucherOrderService.class);
        RollbackAlertService alertService = mock(RollbackAlertService.class);
        RedisCache redisCache = mock(RedisCache.class);
        Acknowledgment ack = mock(Acknowledgment.class);

        when(redisCache.hGet(any(), eq("55555:rollback"))).thenReturn("{\"orderId\":\"55555\"}");

        SeckillOrderDlqConsumer consumer = new SeckillOrderDlqConsumer(orderService, alertService);
        consumer.setRedisCache(redisCache);

        SeckillOrderMessage msg = SeckillOrderMessage.builder()
                .orderId(55555L).userId(1000L).voucherId(2001L).traceId("tr-55").build();
        ConsumerRecord<String, String> record = new ConsumerRecord<>(
                MqConstants.TOPIC_SECKILL_ORDER_DLQ, 0, 0L, "55555",
                MessageJsonCodec.serialize(MessageExtend.of(MqConstants.TOPIC_SECKILL_ORDER_DLQ, "55555", msg))
        );

        consumer.onDeadLetter(record, ack);
        verify(orderService, never()).rollbackFailedSeckillOrder(anyLong(), anyLong(), anyLong(), anyString(), any(), anyString());
        verify(ack).acknowledge();
    }

    @Test
    void paymentCallbackShouldValidateAmountDistinctTradeNoAndNonceReplay() {
        RedisCache redisCache = mock(RedisCache.class);
        VoucherOrderMapper orderMapper = mock(VoucherOrderMapper.class);
        VoucherMapper voucherMapper = mock(VoucherMapper.class);
        VoucherOrderRouterService routerService = mock(VoucherOrderRouterService.class);
        RollbackAlertService alertService = mock(RollbackAlertService.class);

        VoucherOrder liveOrder = VoucherOrder.builder()
                .id(91001L).userId(1000L).voucherId(2001L)
                .status(OrderStatus.UNPAID.getCode())
                .build();

        VoucherOrderService service = new VoucherOrderService(
                redisCache,
                new SnowflakeIdGenerator(1L, 1L, 1704067200000L, 5L),
                mock(SeckillVoucherService.class),
                mock(SeckillVoucherMapper.class),
                voucherMapper,
                mock(UserInfoService.class),
                routerService,
                mock(VoucherReconcileLogService.class),
                mock(RollbackFailureLogService.class),
                alertService,
                mock(ShopTopBuyerService.class),
                mock(AutoIssueVoucherService.class),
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

        when(routerService.findByOrderId(91001L)).thenReturn(
                VoucherOrderRouter.builder().orderId(91001L).userId(1000L).voucherId(2001L).build()
        );
        when(voucherMapper.selectById(2001L)).thenReturn(Voucher.builder().id(2001L).payValue(9900L).build());

        // 1. Reject mismatched payment amount
        PaymentCallbackDto wrongAmt = PaymentCallbackDto.builder()
                .orderId(91001L).payType(1).payTradeNo("T-AMT").payAmount(1L)
                .timestamp(DateUtils.currentEpochSecond()).nonce("n-amt").build();
        wrongAmt.setSignature(service.computePaymentSignature(wrongAmt));
        BaseException amtEx = assertThrows(BaseException.class, () -> service.handlePaymentCallback(wrongAmt));
        assertEquals(BaseCode.PARAMETER_ERROR.getCode(), amtEx.getCode());

        // 2. Reject cross-order/cross-trade nonce replay
        when(redisCache.setIfAbsent(any(), anyString(), anyLong(), any())).thenReturn(false);
        when(redisCache.get(any())).thenReturn("99999:OTHER-TRADE");
        PaymentCallbackDto replayedNonce = PaymentCallbackDto.builder()
                .orderId(91001L).payType(1).payTradeNo("T-NEW").payAmount(9900L)
                .timestamp(DateUtils.currentEpochSecond()).nonce("n-reused").build();
        replayedNonce.setSignature(service.computePaymentSignature(replayedNonce));
        BaseException nonceEx = assertThrows(BaseException.class, () -> service.handlePaymentCallback(replayedNonce));
        assertEquals(BaseCode.CONFLICT.getCode(), nonceEx.getCode());

        // 3. Reject distinct external payTradeNo on an already PAID order (prevent silent double-charge masking)
        liveOrder.setStatus(OrderStatus.PAID.getCode());
        liveOrder.setPayTradeNo("T-ORIGINAL");
        PaymentCallbackDto secondTrade = PaymentCallbackDto.builder()
                .orderId(91001L).payType(1).payTradeNo("T-SECOND-CHARGE").payAmount(9900L)
                .timestamp(DateUtils.currentEpochSecond()).nonce("n-second").build();
        secondTrade.setSignature(service.computePaymentSignature(secondTrade));
        BaseException dupTradeEx = assertThrows(BaseException.class, () -> service.handlePaymentCallback(secondTrade));
        assertEquals(BaseCode.CONFLICT.getCode(), dupTradeEx.getCode());
        verify(alertService).notifyReconcileDiscrepancy(eq(2001L), eq(91001L), anyString());
    }
}
