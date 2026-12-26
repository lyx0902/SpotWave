package com.spotwave.core.service;

import com.spotwave.common.exception.BaseException;
import com.spotwave.core.cache.LogicalExpireData;
import com.spotwave.core.entity.Shop;
import com.spotwave.core.mapper.SignMapper;
import com.spotwave.idgen.core.SnowflakeIdGenerator;
import com.spotwave.redis.core.RedisCache;
import com.spotwave.redisson.bloom.core.BloomFilterHandler;
import com.spotwave.redisson.bloom.core.BloomFilterRegistry;
import com.spotwave.redisson.lock.core.ServiceLockTool;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CoreLifestyleServicesTest {

    @Test
    @SuppressWarnings("unchecked")
    void shopMultiLevelCacheShouldRejectNonExistentViaBloomFilterAndHitLocalCache() {
        RedisCache redisCache = mock(RedisCache.class);
        BloomFilterRegistry registry = mock(BloomFilterRegistry.class);
        BloomFilterHandler shopFilter = mock(BloomFilterHandler.class);
        ObjectProvider<BloomFilterRegistry> bloomProvider = mock(ObjectProvider.class);
        ObjectProvider<ServiceLockTool> lockProvider = mock(ObjectProvider.class);

        when(bloomProvider.getIfAvailable()).thenReturn(registry);
        when(registry.getOrCreate("shop")).thenReturn(shopFilter);
        when(shopFilter.count()).thenReturn(10L);
        when(shopFilter.contains("999999")).thenReturn(false);

        ShopService shopService = new ShopService(redisCache, bloomProvider, lockProvider);

        // Penetration blocked immediately by BloomFilter
        assertThrows(BaseException.class, () -> shopService.queryById(999999L));

        // Write into multi-level cache and verify instant L1 Caffeine hit
        Shop sample = Shop.builder().id(1L).name("潮汐炙烤屋").typeId(1L).score(48).build();
        shopService.writeShopCache(sample);
        Shop loaded = shopService.queryById(1L);
        assertNotNull(loaded);
        assertEquals("潮汐炙烤屋", loaded.getName());
    }

    @Test
    @SuppressWarnings("unchecked")
    void userServiceShouldComputeConsecutiveSignDaysAndUv() {
        RedisCache redisCache = mock(RedisCache.class);
        UserPhoneService phoneService = mock(UserPhoneService.class);
        UserInfoService infoService = mock(UserInfoService.class);
        SignMapper signMapper = mock(SignMapper.class);
        SnowflakeIdGenerator idGen = new SnowflakeIdGenerator(1L, 1L, 1704067200000L, 5L);
        ObjectProvider<BloomFilterRegistry> bloomProvider = mock(ObjectProvider.class);

        UserService userService = new UserService(redisCache, phoneService, infoService, signMapper, idGen, bloomProvider);

        // 0b110111 -> 3 trailing consecutive ones
        assertEquals(3, userService.countTrailingOnes(0b110111L));
        assertEquals(0, userService.countTrailingOnes(0b110110L));
        assertEquals(5, userService.countTrailingOnes(0b11111L));

        when(redisCache.pfCount(any())).thenReturn(128L);
        assertEquals(128L, userService.getDailyUv("20261226"));

        LogicalExpireData<String> data = new LogicalExpireData<>("ok", Instant.now().getEpochSecond() - 10);
        assertEquals(true, data.isExpired(Instant.now().getEpochSecond()));
    }
}
