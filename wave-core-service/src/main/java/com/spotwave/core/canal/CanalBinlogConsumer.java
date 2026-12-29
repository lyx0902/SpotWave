package com.spotwave.core.canal;

import com.alibaba.fastjson2.JSON;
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
import com.spotwave.redis.core.RedisKeyBuild;
import com.spotwave.redis.core.RedisKeyManage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

/**
 * Consumes Canal MySQL Binlog events from Kafka to asynchronously invalidate and rebuild
 * Caffeine, Redis, and OpenResty edge caches — decoupling DB writes from cache synchronization (U4).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CanalBinlogConsumer {

    private final CanalSyncProperties properties;
    private final ShopService shopService;
    private final ShopMapper shopMapper;
    private final VoucherMapper voucherMapper;
    private final SeckillVoucherMapper seckillVoucherMapper;
    private final SeckillVoucherService seckillVoucherService;
    private final SeckillVoucherLocalCache seckillVoucherLocalCache;
    private final CacheInvalidateProducer cacheInvalidateProducer;
    private final RedisCache redisCache;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2))
            .build();

    @KafkaListener(
            topics = "${spotwave.canal-sync.topic:spotwave-canal-binlog}",
            groupId = "spotwave-canal-binlog-sync-group",
            autoStartup = "${spotwave.canal-sync.enabled:true}",
            concurrency = "1",
            containerPostProcessor = "canalRecovery"
    )
    public void onBinlogRecord(ConsumerRecord<String, String> record, Acknowledgment acknowledgment) {
        if (!properties.isEnabled()) throw new IllegalStateException("Canal sync disabled");
        CanalBinlogMessage message = JSON.parseObject(record.value(), CanalBinlogMessage.class);
        if (message == null || message.getTable() == null || message.getType() == null) {
            throw new IllegalArgumentException("Incomplete Canal record");
        }
        processBinlogMessage(message);
        acknowledgment.acknowledge();
    }

    public int processBinlogMessage(CanalBinlogMessage msg) {
        if (!properties.isEnabled() || msg == null || Boolean.TRUE.equals(msg.getIsDdl())) {
            return 0;
        }
        String table = msg.getTable();
        String opType = msg.getType() == null ? "" : msg.getType().toUpperCase();
        if (table == null || msg.getData() == null || msg.getData().isEmpty()) {
            throw new IllegalArgumentException("Missing Canal row data");
        }

        int processed = 0;
        if ("tb_shop".equalsIgnoreCase(table)) {
            for (Map<String, String> row : msg.getData()) {
                Long shopId = parseLong(row.get("id"));
                if (shopId == null) {
                    throw new IllegalArgumentException("Invalid Canal primary key for " + table);
                }
                handleShopChange(shopId, opType);
                processed++;
            }
        } else if (table.matches("(?i)tb_seckill_voucher(_[0-9]+)?")) {
            for (Map<String, String> row : msg.getData()) {
                Long voucherId = parseLong(row.get("voucher_id"));
                if (voucherId == null) {
                    throw new IllegalArgumentException("Invalid Canal primary key for " + table);
                }
                handleVoucherChange(voucherId, opType);
                processed++;
            }
        } else if (table.matches("(?i)tb_voucher(_[0-9]+)?")) {
            for (Map<String, String> row : msg.getData()) {
                Long voucherId = parseLong(row.get("id"));
                if (voucherId == null) {
                    throw new IllegalArgumentException("Invalid Canal primary key for " + table);
                }
                handleVoucherChange(voucherId, opType);
                processed++;
            }
        }
        return processed;
    }

    private void handleShopChange(Long shopId, String opType) {
        shopService.evictShopCache(shopId);
        // Replays may arrive after a delete/reinsert. Always use current state.
        Shop latest = shopMapper.selectById(shopId);
        if (latest != null) {
            shopService.writeShopCache(latest);
        }
        cacheInvalidateProducer.broadcastSync(null, shopId, "CANAL_SHOP_" + opType, 0L);
        evictOpenRestyShopEdgeCache(shopId);
        log.info("Canal synced tb_shop change: shopId={}, op={}", shopId, opType);
    }

    private void handleVoucherChange(Long voucherId, String opType) {
        seckillVoucherLocalCache.evict(voucherId);
        redisCache.delete(RedisKeyBuild.createRedisKey(RedisKeyManage.SECKILL_VOUCHER_META, voucherId));
        Voucher v = voucherMapper.selectById(voucherId);
        SeckillVoucher sv = seckillVoucherMapper.selectById(voucherId);
        if (v != null && sv != null) {
            seckillVoucherService.warmSeckillVoucher(v, sv, false);
        } else if ("DELETE".equals(opType)) {
            redisCache.delete(RedisKeyBuild.createRedisKey(RedisKeyManage.SECKILL_STOCK, voucherId));
        }
        cacheInvalidateProducer.broadcastSync(voucherId, null, "CANAL_VOUCHER_" + opType, 0L);
        log.info("Canal synced voucher change: voucherId={}, op={}", voucherId, opType);
    }

    private void evictOpenRestyShopEdgeCache(Long shopId) {
        if (!properties.isOpenrestyEvictEnabled()) {
            return;
        }
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(properties.getOpenrestyEvictUrl() + "?shopId=" + shopId))
                    .timeout(Duration.ofSeconds(2))
                    .GET()
                    .build();
            int status = httpClient.send(req, HttpResponse.BodyHandlers.discarding()).statusCode();
            if (status != 200) throw new IllegalStateException("OpenResty eviction HTTP " + status);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted during edge eviction", ex);
        } catch (java.io.IOException ex) {
            throw new IllegalStateException("OpenResty eviction failed", ex);
        }
    }

    private Long parseLong(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
