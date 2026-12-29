package com.spotwave.core.service;

import com.alibaba.fastjson2.JSON;
import com.spotwave.common.enums.OrderStatus;
import com.spotwave.common.exception.BaseException;
import com.spotwave.core.cache.LogicalExpireData;
import com.spotwave.core.config.OrderTimeoutProperties;
import com.spotwave.core.entity.Shop;
import com.spotwave.core.entity.VoucherOrder;
import com.spotwave.core.entity.VoucherOrderRouter;
import com.spotwave.core.mapper.VoucherOrderMapper;
import com.spotwave.parameter.dto.OrderQueryDto;
import com.spotwave.redis.core.RedisCache;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SuppressWarnings("unchecked")
class ReliabilityTest {
    private final RedisCache redis = mock(RedisCache.class);
    private final Shop db = Shop.builder().id(5L).name("new").build();
    private final ShopService shops = spy(new ShopService(redis, mock(ObjectProvider.class), mock(ObjectProvider.class)));

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"{", "{}", "{\"id\":5}", "{\"data\":{\"id\":6},\"expireEpochSecond\":9999999999}"})
    void rebuildOnlyBadEntry(String raw) {
        when(redis.get(any())).thenReturn(raw);
        doReturn(db).when(shops).getById(5L);
        assertSame(db, shops.queryById(5L));
        assertSame(db, shops.queryById(5L));
        verify(shops).getById(5L);
        verify(shops).writeShopCache(db);
    }

    @Test
    void typedHitAfterLockRecheck() {
        String raw = JSON.toJSONString(new LogicalExpireData<>(db, Long.MAX_VALUE));
        when(redis.get(any())).thenReturn(null, raw);
        assertEquals("new", shops.queryById(5L).getName());
        shops.evictLocalShop(5L);
        assertEquals("new", shops.queryById(5L).getName());
        verify(shops, never()).getById(any());
    }

    @Test
    void staleReadersShareOneAsyncRebuild() throws Exception {
        var old = Shop.builder().id(5L).name("old").build();
        when(redis.get(any())).thenReturn(JSON.toJSONString(new LogicalExpireData<>(old, 1L)));
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        doAnswer(i -> {
            started.countDown();
            assertTrue(release.await(5, TimeUnit.SECONDS));
            return db;
        }).when(shops).getById(5L);
        assertEquals("old", shops.queryById(5L).getName());
        assertTrue(started.await(5, TimeUnit.SECONDS));
        try {
            for (int i = 0; i < 20; i++) assertEquals("old", shops.queryById(5L).getName());
        } finally {
            release.countDown();
        }
        verify(shops, timeout(3000)).writeShopCache(db);
        verify(shops).getById(5L);
    }

    @Test
    void rejectMissingKeysAndForeignRoutesBeforeSql() {
        var routes = mock(VoucherOrderRouterService.class);
        var orders = mock(VoucherOrderService.class, CALLS_REAL_METHODS);
        ReflectionTestUtils.setField(orders, "orderRouterService", routes);
        ReflectionTestUtils.setField(orders, "redisCache", redis);
        when(routes.findByOrderId(7L)).thenReturn(VoucherOrderRouter.builder().userId(2L).voucherId(8L).build());
        assertThrows(BaseException.class, () -> orders.queryOrders(new OrderQueryDto()));
        assertThrows(BaseException.class, () -> orders.findShardedOrder(7L, 1L, null));
        assertThrows(BaseException.class, () -> orders.queryOrderStatus(7L, 1L));
        assertThrows(BaseException.class, () -> orders.queryOrderRouter(7L, 1L));
        assertThrows(BaseException.class, () -> orders.queryOrders(OrderQueryDto.builder().orderId(7L).userId(1L).build()));
    }

    @Test
    void restartRescansDurableStateAndContinuesAfterFailure() {
        var mapper = mock(VoucherOrderMapper.class);
        var orders = mock(VoucherOrderService.class);
        var props = new OrderTimeoutProperties();
        when(mapper.overdue(eq(OrderStatus.UNPAID.getCode()), any(LocalDateTime.class), eq(0L)))
                .thenReturn(List.of(VoucherOrder.builder().id(1L).userId(2L).voucherId(3L).build(),
                        VoucherOrder.builder().id(4L).userId(2L).voucherId(3L).build()));
        when(orders.closeTimeoutOrder(1L, 2L, 3L, "timeout-1")).thenThrow(new IllegalStateException()).thenReturn(true);
        for (int i = 0; i < 2; i++) {
            new OrderTimeoutRecovery(mapper, orders, props, mock(ObjectProvider.class)).recover();
        }
        verify(orders, times(2)).closeTimeoutOrder(1L, 2L, 3L, "timeout-1");
        verify(orders, times(2)).closeTimeoutOrder(4L, 2L, 3L, "timeout-4");
    }
}
