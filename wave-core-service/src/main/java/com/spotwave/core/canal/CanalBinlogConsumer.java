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
import com.spotwave.redisson.bloom.core.BloomFilterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.geo.Point;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Consumes Canal MySQL Binlog events from Kafka to asynchronously invalidate and rebuild
 * Caffeine, Redis, and OpenResty edge caches — decoupling DB writes from cache synchronization (U4).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CanalBinlogConsumer {

    private static final Set<String> DML_TYPES = Set.of("INSERT", "UPDATE", "DELETE");
    private static final Set<String> VOLATILE_STOCK_ONLY_COLUMNS = Set.of("stock", "update_time");

    private final CanalSyncProperties properties;
    private final ShopService shopService;
    private final ShopMapper shopMapper;
    private final VoucherMapper voucherMapper;
    private final SeckillVoucherMapper seckillVoucherMapper;
    private final SeckillVoucherService seckillVoucherService;
    private final SeckillVoucherLocalCache seckillVoucherLocalCache;
    private final CacheInvalidateProducer cacheInvalidateProducer;
    private final RedisCache redisCache;
    private BloomFilterRegistry bloomFilterRegistry;

    @Autowired(required = false)
    public void setBloomFilterRegistry(BloomFilterRegistry bloomFilterRegistry) {
        this.bloomFilterRegistry = bloomFilterRegistry;
    }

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
        if (message == null) {
            throw new IllegalArgumentException("Incomplete Canal record");
        }
        // Gracefully ignore benign DDL or non-DML events before validating table/data (prevents false DLQ alerts)
        if (Boolean.TRUE.equals(message.getIsDdl())) {
            log.debug("Ignored benign Canal DDL event: table={}, type={}", message.getTable(), message.getType());
            acknowledgment.acknowledge();
            return;
        }
        String opType = message.getType() == null ? "" : message.getType().toUpperCase();
        if (!DML_TYPES.contains(opType)) {
            log.debug("Ignored non-DML Canal event: table={}, type={}", message.getTable(), message.getType());
            acknowledgment.acknowledge();
            return;
        }
        if (message.getTable() == null) {
            throw new IllegalArgumentException("Incomplete Canal DML record missing table");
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
        if (!DML_TYPES.contains(opType)) {
            return 0;
        }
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
            List<Map<String, String>> oldRows = msg.getOld();
            for (int i = 0; i < msg.getData().size(); i++) {
                Map<String, String> row = msg.getData().get(i);
                Long voucherId = parseLong(row.get("voucher_id"));
                if (voucherId == null) {
                    throw new IllegalArgumentException("Invalid Canal primary key for " + table);
                }
                // Skip cluster-wide metadata eviction storm when flash-sale DB deductions only change stock/update_time
                if ("UPDATE".equals(opType) && isStockOnlyChange(oldRows, i)) {
                    log.debug("Skipped Canal metadata broadcast for stock-only update on voucherId={}", voucherId);
                    continue;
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

    private boolean isStockOnlyChange(List<Map<String, String>> oldRows, int index) {
        if (oldRows == null || index >= oldRows.size()) {
            return false;
        }
        Map<String, String> changedCols = oldRows.get(index);
        if (changedCols == null || changedCols.isEmpty()) {
            return false;
        }
        for (String col : changedCols.keySet()) {
            if (!VOLATILE_STOCK_ONLY_COLUMNS.contains(col.toLowerCase())) {
                return false;
            }
        }
        return true;
    }

    private void handleShopChange(Long shopId, String opType) {
        shopService.evictShopCache(shopId);
        // Replays may arrive after a delete/reinsert. Always use current state.
        Shop latest = shopMapper.selectById(shopId);
        if (latest != null) {
            shopService.writeShopCache(latest);
            if (bloomFilterRegistry != null) {
                bloomFilterRegistry.getOrCreate("shop").add(String.valueOf(shopId));
            }
            if (latest.getX() != null && latest.getY() != null) {
                Point point = new Point(latest.getX(), latest.getY());
                if (latest.getTypeId() != null) {
                    redisCache.geoAdd(
                            RedisKeyBuild.createRedisKey(RedisKeyManage.SHOP_GEO, latest.getTypeId()),
                            point, String.valueOf(shopId)
                    );
                }
                redisCache.geoAdd(
                        RedisKeyBuild.createRedisKey(RedisKeyManage.SHOP_GEO, 0L),
                        point, String.valueOf(shopId)
                );
            }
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
            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(properties.getOpenrestyEvictUrl() + "?shopId=" + shopId))
                    .timeout(Duration.ofSeconds(2))
                    .POST(HttpRequest.BodyPublishers.noBody());
            if (properties.getOpenrestyEvictToken() != null && !properties.getOpenrestyEvictToken().isBlank()) {
                reqBuilder.header("X-Internal-Token", properties.getOpenrestyEvictToken());
            }
            int status = httpClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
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
