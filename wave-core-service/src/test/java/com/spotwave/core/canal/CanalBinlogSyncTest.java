package com.spotwave.core.canal;

import com.spotwave.core.cache.SeckillVoucherLocalCache;
import com.spotwave.core.entity.SeckillVoucher;
import com.spotwave.core.entity.Shop;
import com.spotwave.core.entity.Voucher;
import com.spotwave.core.mapper.SeckillVoucherMapper;
import com.spotwave.core.mapper.ShopMapper;
import com.spotwave.core.mapper.VoucherMapper;
import com.spotwave.core.mq.producer.CacheInvalidateProducer;
import com.spotwave.core.service.SeckillVoucherService;
import com.spotwave.core.service.ShopService;
import com.spotwave.redis.core.RedisCache;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CanalBinlogSyncTest {

    @Test
    void shouldSyncShopAndSeckillVoucherCachesAndRespectDisableToggle() {
        CanalSyncProperties props = new CanalSyncProperties();
        props.setEnabled(true);
        ShopService shopService = mock(ShopService.class);
        ShopMapper shopMapper = mock(ShopMapper.class);
        VoucherMapper voucherMapper = mock(VoucherMapper.class);
        SeckillVoucherMapper svMapper = mock(SeckillVoucherMapper.class);
        SeckillVoucherService svService = mock(SeckillVoucherService.class);
        SeckillVoucherLocalCache localCache = mock(SeckillVoucherLocalCache.class);
        CacheInvalidateProducer invalidateProducer = mock(CacheInvalidateProducer.class);
        RedisCache redisCache = mock(RedisCache.class);

        when(shopMapper.selectById(1L)).thenReturn(Shop.builder().id(1L).name("潮汐炙烤屋").build());
        when(voucherMapper.selectById(2001L)).thenReturn(Voucher.builder().id(2001L).title("秒杀券").build());
        when(svMapper.selectById(2001L)).thenReturn(SeckillVoucher.builder().voucherId(2001L).stock(80).build());

        CanalBinlogConsumer consumer = new CanalBinlogConsumer(
                props, shopService, shopMapper, voucherMapper, svMapper,
                svService, localCache, invalidateProducer, redisCache
        );

        CanalBinlogMessage shopUpdate = CanalBinlogMessage.builder()
                .database("wave_0").table("tb_shop").type("UPDATE").isDdl(false)
                .data(List.of(Map.of("id", "1", "name", "潮汐炙烤屋")))
                .build();
        assertEquals(1, consumer.processBinlogMessage(shopUpdate));
        verify(shopService).evictShopCache(1L);
        verify(shopService).writeShopCache(any(Shop.class));

        CanalBinlogMessage svUpdate = CanalBinlogMessage.builder()
                .database("wave_1").table("tb_seckill_voucher_0").type("UPDATE").isDdl(false)
                .data(List.of(Map.of("voucher_id", "2001", "stock", "80")))
                .build();
        assertEquals(1, consumer.processBinlogMessage(svUpdate));
        verify(localCache).evict(2001L);
        verify(svService).warmSeckillVoucher(any(Voucher.class), any(SeckillVoucher.class), eq(false));

        var ack = mock(org.springframework.kafka.support.Acknowledgment.class);
        shopUpdate.setType("DELETE");
        var record = new org.apache.kafka.clients.consumer.ConsumerRecord<String, String>("cdc", 0, 1L,
                null, com.alibaba.fastjson2.JSON.toJSONString(shopUpdate));
        when(shopMapper.selectById(1L)).thenThrow(new IllegalStateException()).thenReturn(Shop.builder().id(1L).build());
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> consumer.onBinlogRecord(record, ack));
        verify(ack, never()).acknowledge();
        consumer.onBinlogRecord(record, ack);
        verify(shopService, org.mockito.Mockito.times(2)).writeShopCache(any(Shop.class));
        verify(ack).acknowledge();

        // Disabled switch skips processing completely
        props.setEnabled(false);
        assertEquals(0, consumer.processBinlogMessage(shopUpdate));
        verify(shopService, never()).evictShopCache(999L);
    }
}
