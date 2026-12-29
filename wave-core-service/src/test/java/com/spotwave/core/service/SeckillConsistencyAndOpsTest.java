package com.spotwave.core.service;

import com.spotwave.common.enums.BaseCode;
import com.spotwave.common.enums.SeckillOrderOperate;
import com.spotwave.common.enums.SubscribeStatus;
import com.spotwave.common.exception.BaseException;
import com.spotwave.core.cache.SeckillVoucherCacheValue;
import com.spotwave.core.cache.SeckillVoucherLocalCache;
import com.spotwave.core.delay.SeckillReminderConsumerTask;
import com.spotwave.core.entity.RollbackFailureLog;
import com.spotwave.core.entity.SeckillVoucher;
import com.spotwave.core.entity.Voucher;
import com.spotwave.core.mapper.SeckillVoucherMapper;
import com.spotwave.core.mapper.ShopMapper;
import com.spotwave.core.mapper.VoucherMapper;
import com.spotwave.core.mq.producer.CacheInvalidateProducer;
import com.spotwave.core.mq.producer.SeckillOrderProducer;
import com.spotwave.idgen.core.SnowflakeIdGenerator;
import com.spotwave.parameter.dto.SeckillOrderDto;
import com.spotwave.parameter.dto.SeckillReminderMessageDto;
import com.spotwave.parameter.dto.VoucherSubscribeDto;
import com.spotwave.parameter.vo.ReconcileSummaryVo;
import com.spotwave.parameter.vo.VoucherSubscribeStatusVo;
import com.spotwave.redis.core.RedisCache;
import com.spotwave.redis.ratelimit.core.RateLimitService;
import com.spotwave.redis.ratelimit.core.SeckillAccessTokenService;
import com.spotwave.redisson.delay.core.DelayQueueContext;
import com.spotwave.redisson.lock.core.ServiceLockTool;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SeckillConsistencyAndOpsTest {

    @Test
    void localCacheShouldComputeDynamicEndTimeTtl() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 26, 12, 0, 0);
        SeckillVoucherCacheValue active = SeckillVoucherCacheValue.builder()
                .voucherId(2001L)
                .endTime(now.plusMinutes(5))
                .build();
        long activeNanos = SeckillVoucherLocalCache.computeExpireNanos(active, now);
        assertEquals(TimeUnit.MINUTES.toNanos(5), activeNanos);

        SeckillVoucherCacheValue expired = SeckillVoucherCacheValue.builder()
                .voucherId(2002L)
                .endTime(now.minusMinutes(10))
                .build();
        long expiredNanos = SeckillVoucherLocalCache.computeExpireNanos(expired, now);
        assertEquals(TimeUnit.SECONDS.toNanos(30), expiredNanos);

        SeckillVoucherLocalCache localCache = new SeckillVoucherLocalCache();
        localCache.put(2001L, active);
        assertEquals(2001L, localCache.get(2001L).getVoucherId());
        localCache.evict(2001L);
        assertEquals(null, localCache.get(2001L));
    }

    @Test
    @SuppressWarnings("unchecked")
    void memberLevelEligibilityShouldEnforceMinLevelAndAllowedList() {
        SeckillVoucherService service = new SeckillVoucherService(
                mock(VoucherMapper.class),
                mock(RedisCache.class),
                new SeckillVoucherLocalCache(),
                mock(CacheInvalidateProducer.class),
                mock(VoucherReconcileLogService.class),
                mock(AutoIssueVoucherService.class),
                mock(ObjectProvider.class),
                mock(ObjectProvider.class)
        );
        SeckillVoucherCacheValue vipVoucher = SeckillVoucherCacheValue.builder()
                .voucherId(2002L)
                .minLevel(3)
                .allowedLevels("3,5,8")
                .build();

        service.verifyMemberLevelEligibility(vipVoucher, 5);
        assertThrows(BaseException.class, () -> service.verifyMemberLevelEligibility(vipVoucher, 2));
        assertThrows(BaseException.class, () -> service.verifyMemberLevelEligibility(vipVoucher, 4));
    }

    @Test
    @SuppressWarnings("unchecked")
    void seckillOrderShouldRollbackAndAlertWhenKafkaAndRollbackBothFail() {
        RedisCache redisCache = mock(RedisCache.class);
        SnowflakeIdGenerator idGen = new SnowflakeIdGenerator(1L, 1L, 1704067200000L, 5L);
        SeckillVoucherService svService = mock(SeckillVoucherService.class);
        SeckillVoucherMapper svMapper = mock(SeckillVoucherMapper.class);
        VoucherMapper voucherMapper = mock(VoucherMapper.class);
        UserInfoService userInfoService = mock(UserInfoService.class);
        VoucherOrderRouterService routerService = mock(VoucherOrderRouterService.class);
        VoucherReconcileLogService reconcileLogService = mock(VoucherReconcileLogService.class);
        RollbackFailureLogService failureLogService = mock(RollbackFailureLogService.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        ObjectProvider<io.micrometer.core.instrument.MeterRegistry> meterProvider = mock(ObjectProvider.class);
        when(meterProvider.getIfAvailable()).thenReturn(meterRegistry);
        RollbackAlertService alertService = new RollbackAlertService(meterProvider);

        SeckillOrderProducer producer = mock(SeckillOrderProducer.class);
        CacheInvalidateProducer invalidateProducer = mock(CacheInvalidateProducer.class);
        SeckillVoucherLocalCache localCache = new SeckillVoucherLocalCache();
        ObjectProvider<RateLimitService> rateLimitProvider = mock(ObjectProvider.class);
        ObjectProvider<SeckillAccessTokenService> tokenProvider = mock(ObjectProvider.class);
        ObjectProvider<ServiceLockTool> lockProvider = mock(ObjectProvider.class);

        SeckillVoucherCacheValue meta = SeckillVoucherCacheValue.builder()
                .voucherId(2001L)
                .shopId(1L)
                .status(1)
                .minLevel(0)
                .beginTime(LocalDateTime.now().minusHours(1))
                .endTime(LocalDateTime.now().plusHours(2))
                .build();

        when(userInfoService.getMemberLevel(1000L)).thenReturn(8);
        when(svService.loadVoucherMeta(2001L)).thenReturn(meta);
        // First Lua call (seckillVoucher.lua) succeeds -> code=0, before=10, after=9
        // Second Lua call (seckillVoucherRollBack.lua) throws Redis error to test failure audit + alert!
        when(redisCache.executeScript(any(RedisScript.class), anyList(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(0L, 10L, 9L, Instant.now().getEpochSecond()));
        when(redisCache.executeScript(any(RedisScript.class), anyList(), any(), any(), any(), any(), any(), any()))
                .thenThrow(new RuntimeException("Redis cluster unreachable"));
        when(producer.sendSync(anyString(), any())).thenThrow(new RuntimeException("Kafka broker timeout"));
        when(failureLogService.recordFailure(anyLong(), anyLong(), anyLong(), anyString(), any(), anyString(), anyMap()))
                .thenReturn(RollbackFailureLog.builder().id(99L).orderId(1L).userId(1000L).voucherId(2001L).reason("err").build());

        VoucherOrderService orderService = new VoucherOrderService(
                redisCache, idGen, svService, svMapper, voucherMapper, userInfoService,
                routerService, reconcileLogService, failureLogService, alertService,
                mock(ShopTopBuyerService.class), mock(AutoIssueVoucherService.class),
                producer, invalidateProducer, localCache,
                rateLimitProvider, tokenProvider, lockProvider
        );

        // Verify Lua state machine error code mapping
        BaseException repeatEx = assertThrows(BaseException.class, () -> orderService.checkLuaSeckillCode(6L));
        assertEquals(BaseCode.SECKILL_REPEAT_ORDER.getCode(), repeatEx.getCode());
        BaseException stockEx = assertThrows(BaseException.class, () -> orderService.checkLuaSeckillCode(5L));
        assertEquals(BaseCode.SECKILL_STOCK_NOT_ENOUGH.getCode(), stockEx.getCode());

        // Trigger seckill -> Kafka fails -> Rollback fails -> RollbackFailureLog saved + Alert counter incremented!
        assertThrows(BaseException.class, () ->
                orderService.seckillVoucher(1000L, SeckillOrderDto.builder().voucherId(2001L).build()));
        verify(failureLogService).recordFailure(anyLong(), eq(1000L), eq(2001L), anyString(),
                eq(SeckillOrderOperate.ROLLBACK_STOCK_AND_USER), anyString(), anyMap());
        assertEquals(1.0, meterRegistry.counter("spotwave_seckill_rollback_failures_total").count());
        assertEquals(1, alertService.getRecentAlerts().size());
    }

    @Test
    @SuppressWarnings("unchecked")
    void reconciliationShouldDetectAndCompensateOneSidedRedisDeduction() {
        RedisCache redisCache = mock(RedisCache.class);
        SeckillVoucherMapper svMapper = mock(SeckillVoucherMapper.class);
        VoucherOrderService orderService = mock(VoucherOrderService.class);
        VoucherOrderRouterService routerService = mock(VoucherOrderRouterService.class);
        VoucherReconcileLogService reconcileLogService = mock(VoucherReconcileLogService.class);
        ObjectProvider<io.micrometer.core.instrument.MeterRegistry> meterProvider = mock(ObjectProvider.class);
        RollbackAlertService alertService = new RollbackAlertService(meterProvider);
        ObjectProvider<ServiceLockTool> lockProvider = mock(ObjectProvider.class);

        long oldTs = Instant.now().getEpochSecond() - 120L;
        Map<Object, Object> traces = new LinkedHashMap<>();
        traces.put("77777", "{\"orderId\":\"77777\",\"userId\":\"1001\",\"voucherId\":\"2001\",\"traceId\":\"tr-1\",\"beforeQty\":10,\"changeQty\":-1,\"afterQty\":9,\"logType\":1,\"ts\":" + oldTs + "}");

        when(redisCache.hEntries(any())).thenReturn(traces);
        when(routerService.findByOrderId(77777L)).thenReturn(null);
        when(orderService.rollbackFailedSeckillOrder(eq(77777L), eq(1001L), eq(2001L), eq("tr-1"),
                eq(SeckillOrderOperate.ROLLBACK_STOCK_AND_USER), anyString())).thenReturn(true);

        ReconciliationTaskService taskService = new ReconciliationTaskService(
                redisCache, svMapper, orderService, routerService, reconcileLogService, alertService, lockProvider
        );

        ReconcileSummaryVo summary = taskService.reconcileSingleVoucher(2001L, 30L);
        assertEquals(1, summary.getScannedCount());
        assertEquals(1, summary.getCompensatedCount());
        assertEquals(0, summary.getManualRequiredCount());
        assertEquals(1, alertService.getRecentAlerts().size());
    }

    @Test
    @SuppressWarnings("unchecked")
    void restockSubscriptionAndPreSaleReminderShouldEnforceDedupAndFrequencyCap() {
        RedisCache redisCache = mock(RedisCache.class);
        VoucherMapper voucherMapper = mock(VoucherMapper.class);
        SeckillVoucherMapper svMapper = mock(SeckillVoucherMapper.class);
        ShopMapper shopMapper = mock(ShopMapper.class);
        ObjectProvider<DelayQueueContext> delayProvider = mock(ObjectProvider.class);

        when(svMapper.selectById(2003L)).thenReturn(SeckillVoucher.builder().voucherId(2003L).stock(0).build());
        when(voucherMapper.selectById(2003L)).thenReturn(Voucher.builder().id(2003L).title("拉面双人秒杀券").build());
        when(redisCache.get(any())).thenReturn("0");
        when(redisCache.zCard(any())).thenReturn(1L);
        when(redisCache.zScore(any(), eq("1001"))).thenReturn(1000.0);
        when(redisCache.hEntries(any())).thenReturn(Map.of("status", String.valueOf(SubscribeStatus.SUBSCRIBED.getCode())));
        when(redisCache.zRange(any(), anyLong(), anyLong())).thenReturn(Set.of("1001"));
        when(redisCache.zRemove(any(), eq("1001"))).thenReturn(1L);

        AutoIssueVoucherService autoIssueService = new AutoIssueVoucherService(
                redisCache, voucherMapper, svMapper, shopMapper, delayProvider
        );
        VoucherSubscribeStatusVo status = autoIssueService.subscribe(1001L,
                VoucherSubscribeDto.builder().voucherId(2003L).build());
        assertTrue(status.getSubscribed());

        int woken = autoIssueService.notifySubscribersOnStockAvailable(2003L, 5, "ORDER_CANCEL");
        assertEquals(1, woken);
        assertEquals(1, autoIssueService.getRestockNotificationFeed().size());

        // Verify 2-min pre-sale reminder consumer dedup & frequency cap
        UserInfoService userInfoService = mock(UserInfoService.class);
        ShopTopBuyerService topBuyerService = mock(ShopTopBuyerService.class);
        when(userInfoService.getMemberLevel(1000L)).thenReturn(8);
        when(userInfoService.getMemberLevel(1003L)).thenReturn(1);
        when(topBuyerService.queryTopBuyerUserIds(eq(1L), any(), anyInt())).thenReturn(List.of(1000L));
        when(redisCache.setIfAbsent(any(), eq("1"), anyLong(), any())).thenReturn(true, false);
        when(redisCache.increment(any(), eq(1L))).thenReturn(1L);

        SeckillReminderConsumerTask consumerTask = new SeckillReminderConsumerTask(
                redisCache, userInfoService, topBuyerService
        );
        SeckillReminderMessageDto reminder = SeckillReminderMessageDto.builder()
                .voucherId(2002L)
                .shopId(1L)
                .shopName("潮汐炙烤屋")
                .voucherTitle("VIP专享券")
                .beginTime(LocalDateTime.now().plusMinutes(2))
                .minLevel(3)
                .targetUserIds(List.of(1000L, 1003L))
                .topBuyerLimit(1)
                .build();

        // First call notifies user 1000 (VIP8), filters out user 1003 (VIP1 < minLevel 3)
        assertEquals(1, consumerTask.dispatchReminder(reminder));
        // Second identical call is deduplicated (0 delivered)
        assertEquals(0, consumerTask.dispatchReminder(reminder));
    }
}
