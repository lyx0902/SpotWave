package com.spotwave.core.service;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.TypeReference;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.spotwave.common.constant.LockConstants;
import com.spotwave.common.constant.WaveConstants;
import com.spotwave.common.enums.BaseCode;
import com.spotwave.common.exception.BaseException;
import com.spotwave.common.util.DateUtils;
import com.spotwave.core.cache.LogicalExpireData;
import com.spotwave.core.entity.Shop;
import com.spotwave.core.mapper.ShopMapper;
import com.spotwave.core.mq.producer.CacheInvalidateProducer;
import com.spotwave.core.observability.SpotWaveMetrics;
import com.spotwave.core.search.SearchSyncProducer;
import com.spotwave.redis.core.RedisCache;
import com.spotwave.redis.core.RedisKeyBuild;
import com.spotwave.redis.core.RedisKeyManage;
import com.spotwave.redisson.bloom.core.BloomFilterRegistry;
import com.spotwave.redisson.common.enums.LockType;
import com.spotwave.redisson.lock.core.ServiceLockTool;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResult;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.geo.Metrics;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Merchant service featuring 5-stage multi-level caching:
 * Caffeine -> BloomFilter -> Redis (with Null Sentinel) -> DCL Distributed Lock -> Logical-Expire Async Rebuild,
 * plus Redis GEO nearby merchant search.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ShopService extends ServiceImpl<ShopMapper, Shop> {

    private static final long LOGICAL_EXPIRE_SECONDS = TimeUnit.MINUTES.toSeconds(WaveConstants.CACHE_SHOP_TTL_MINUTES);
    private static final long REDIS_PHYSICAL_TTL_SECONDS = TimeUnit.HOURS.toSeconds(2);

    private final RedisCache redisCache;
    private final ObjectProvider<BloomFilterRegistry> bloomFilterRegistryProvider;
    private final ObjectProvider<ServiceLockTool> serviceLockToolProvider;
    private SpotWaveMetrics spotWaveMetrics;
    private SearchSyncProducer searchSyncProducer;
    private CacheInvalidateProducer cacheInvalidateProducer;
    private volatile boolean shopBloomKnownNonEmpty;

    @Autowired(required = false)
    public void setSpotWaveMetrics(SpotWaveMetrics spotWaveMetrics) {
        this.spotWaveMetrics = spotWaveMetrics;
    }

    @Autowired(required = false)
    public void setSearchSyncProducer(SearchSyncProducer searchSyncProducer) {
        this.searchSyncProducer = searchSyncProducer;
    }

    @Autowired(required = false)
    public void setCacheInvalidateProducer(CacheInvalidateProducer cacheInvalidateProducer) {
        this.cacheInvalidateProducer = cacheInvalidateProducer;
    }

    private final Cache<Long, Shop> localShopCache = Caffeine.newBuilder()
            .maximumSize(5_000)
            .expireAfterWrite(Duration.ofMinutes(5))
            .build();

    private final ExecutorService rebuildExecutor = Executors.newFixedThreadPool(4, r -> {
        Thread t = new Thread(r, "wave-shop-cache-rebuild");
        t.setDaemon(true);
        return t;
    });

    public Shop queryById(Long id) {
        if (id == null || id <= 0) {
            throw new BaseException(BaseCode.SHOP_NOT_EXIST);
        }

        // L1: Caffeine local memory cache
        Shop localHit = localShopCache.getIfPresent(id);
        if (localHit != null) {
            recordCacheMetric("l1_caffeine");
            return localHit;
        }

        // L2: Redisson Bloom Filter penetration guard (caches warmed state to skip redundant count() RPCs)
        BloomFilterRegistry bloomRegistry = bloomFilterRegistryProvider.getIfAvailable();
        if (bloomRegistry != null) {
            var shopFilter = bloomRegistry.getOrCreate("shop");
            boolean ready = shopBloomKnownNonEmpty;
            if (!ready && shopFilter.count() > 0) {
                shopBloomKnownNonEmpty = true;
                ready = true;
            }
            if (ready && !shopFilter.contains(String.valueOf(id))) {
                recordCacheMetric("bloom_reject");
                throw new BaseException(BaseCode.SHOP_NOT_EXIST);
            }
        }

        // L3a: Short-TTL null cache sentinel
        RedisKeyBuild nullKey = RedisKeyBuild.createRedisKey(RedisKeyManage.SHOP_NULL, id);
        if (Boolean.TRUE.equals(redisCache.hasKey(nullKey))) {
            recordCacheMetric("l2_redis");
            throw new BaseException(BaseCode.SHOP_NOT_EXIST);
        }

        // L3b: Redis logical-expire cache
        RedisKeyBuild shopKey = RedisKeyBuild.createRedisKey(RedisKeyManage.SHOP_DETAIL, id);
        String cachedJson = redisCache.get(shopKey);
        LogicalExpireData<Shop> entry = decodeShop(id, cachedJson);
        if (entry != null) {
            recordCacheMetric("l2_redis");
            if (entry.isExpired(DateUtils.currentEpochSecond())) {
                triggerAsyncRebuild(id);
            } else {
                localShopCache.put(id, entry.getData());
            }
            return entry.getData();
        }

        // L4: DCL distributed lock cache rebuild
        return rebuildWithDclLock(id);
    }

    private static final TypeReference<LogicalExpireData<Shop>> SHOP_TYPE =
            new TypeReference<LogicalExpireData<Shop>>() {};

    private LogicalExpireData<Shop> decodeShop(Long id, String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            LogicalExpireData<Shop> entry = JSON.parseObject(raw, SHOP_TYPE.getType());
            if (entry != null && entry.getExpireEpochSecond() != null && entry.getData() != null
                    && id.equals(entry.getData().getId())) {
                return entry;
            }
        } catch (com.alibaba.fastjson2.JSONException ignored) {
            // An old or corrupted value is replaced only after the locked second read.
        }
        return null;
    }

    private Shop rebuildWithDclLock(Long id) {
        ServiceLockTool lockTool = serviceLockToolProvider.getIfAvailable();
        if (lockTool != null) {
            return lockTool.execute(LockType.REENTRANT, LockConstants.SHOP_CACHE_REBUILD,
                    new String[]{String.valueOf(id)}, () -> loadAndCacheShop(id));
        }
        return loadAndCacheShop(id);
    }

    private Shop loadAndCacheShop(Long id) {
        RedisKeyBuild nullKey = RedisKeyBuild.createRedisKey(RedisKeyManage.SHOP_NULL, id);
        if (Boolean.TRUE.equals(redisCache.hasKey(nullKey))) {
            recordCacheMetric("l2_redis");
            throw new BaseException(BaseCode.SHOP_NOT_EXIST);
        }
        RedisKeyBuild shopKey = RedisKeyBuild.createRedisKey(RedisKeyManage.SHOP_DETAIL, id);
        String recheck = redisCache.get(shopKey);
        LogicalExpireData<Shop> entry = decodeShop(id, recheck);
        if (entry != null && !entry.isExpired(DateUtils.currentEpochSecond())) {
            localShopCache.put(id, entry.getData());
            return entry.getData();
        }

        recordCacheMetric("db_fallback");
        Shop shop = getById(id);
        if (shop == null) {
            evictShopCache(id);
            redisCache.set(nullKey, "NULL", WaveConstants.CACHE_NULL_TTL_MINUTES, TimeUnit.MINUTES);
            throw new BaseException(BaseCode.SHOP_NOT_EXIST);
        }

        writeShopCache(shop);
        return shop;
    }

    private final java.util.Set<Long> rebuilding = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private void triggerAsyncRebuild(Long id) {
        if (!rebuilding.add(id)) return;
        rebuildExecutor.submit(() -> {
            try {
                rebuildWithDclLock(id);
            } catch (Exception ex) {
                log.warn("Async logical-expire shop cache rebuild failed for shopId={}: {}", id, ex.getMessage());
            } finally {
                rebuilding.remove(id);
            }
        });
    }

    public void writeShopCache(Shop shop) {
        if (shop == null || shop.getId() == null) {
            return;
        }
        LogicalExpireData<Shop> logicalData = new LogicalExpireData<>(
                shop, DateUtils.currentEpochSecond() + LOGICAL_EXPIRE_SECONDS
        );
        RedisKeyBuild shopKey = RedisKeyBuild.createRedisKey(RedisKeyManage.SHOP_DETAIL, shop.getId());
        redisCache.setJson(shopKey, logicalData, REDIS_PHYSICAL_TTL_SECONDS, TimeUnit.SECONDS);
        redisCache.delete(RedisKeyBuild.createRedisKey(RedisKeyManage.SHOP_NULL, shop.getId()));
        localShopCache.put(shop.getId(), shop);
    }

    public void evictLocalShop(Long id) {
        localShopCache.invalidate(id);
    }

    public void evictAllLocalShops() {
        localShopCache.invalidateAll();
    }

    public void evictShopCache(Long id) {
        if (id == null) {
            return;
        }
        localShopCache.invalidate(id);
        redisCache.delete(RedisKeyBuild.createRedisKey(RedisKeyManage.SHOP_DETAIL, id));
        redisCache.delete(RedisKeyBuild.createRedisKey(RedisKeyManage.SHOP_NULL, id));
    }

    private void recordCacheMetric(String layer) {
        if (spotWaveMetrics != null) {
            spotWaveMetrics.recordCacheAccess(layer);
        }
    }

    /**
     * Queries shops by category; uses Redis GEO spatial index when coordinates (x, y) are supplied.
     */
    public List<Shop> queryShopByType(Long typeId, Integer current, Double x, Double y, String sortBy) {
        int pageNum = current == null || current < 1 ? 1 : current;
        int pageSize = WaveConstants.DEFAULT_PAGE_SIZE;

        if (x == null || y == null) {
            var query = lambdaQuery().eq(typeId != null, Shop::getTypeId, typeId);
            if ("comments".equalsIgnoreCase(sortBy)) {
                query.orderByDesc(Shop::getComments);
            } else if ("score".equalsIgnoreCase(sortBy)) {
                query.orderByDesc(Shop::getScore);
            } else {
                query.orderByDesc(Shop::getSold);
            }
            Page<Shop> page = query.page(new Page<>(pageNum, pageSize));
            return page.getRecords();
        }

        int from = (pageNum - 1) * pageSize;
        int end = pageNum * pageSize;
        RedisKeyBuild geoKey = RedisKeyBuild.createRedisKey(RedisKeyManage.SHOP_GEO, typeId == null ? 0L : typeId);
        GeoResults<RedisGeoCommands.GeoLocation<String>> results =
                redisCache.geoSearch(geoKey, new Point(x, y), new Distance(20.0, Metrics.KILOMETERS), end);
        if (results == null || results.getContent().isEmpty()) {
            return lambdaQuery().eq(typeId != null, Shop::getTypeId, typeId)
                    .page(new Page<>(pageNum, pageSize)).getRecords();
        }

        List<GeoResult<RedisGeoCommands.GeoLocation<String>>> content = results.getContent();
        if (content.size() <= from) {
            return Collections.emptyList();
        }
        List<Long> ids = new ArrayList<>();
        Map<Long, Double> distanceMap = new HashMap<>();
        content.stream().skip(from).forEach(item -> {
            Long shopId = Long.valueOf(item.getContent().getName());
            ids.add(shopId);
            distanceMap.put(shopId, item.getDistance().getValue());
        });

        List<Shop> shops = listByIds(ids);
        Map<Long, Shop> shopMap = new HashMap<>();
        for (Shop s : shops) {
            s.setDistance(distanceMap.get(s.getId()));
            shopMap.put(s.getId(), s);
        }
        List<Shop> ordered = new ArrayList<>(ids.size());
        for (Long id : ids) {
            Shop shop = shopMap.get(id);
            if (shop != null) {
                ordered.add(shop);
            }
        }
        return ordered;
    }

    public List<Shop> queryShopByName(String name, Integer current) {
        int pageNum = current == null || current < 1 ? 1 : current;
        return lambdaQuery()
                .like(name != null && !name.isBlank(), Shop::getName, name)
                .orderByDesc(Shop::getScore)
                .page(new Page<>(pageNum, WaveConstants.DEFAULT_PAGE_SIZE))
                .getRecords();
    }

    @Transactional(rollbackFor = Exception.class)
    public Long saveShop(Shop shop) {
        shop.setCreateTime(LocalDateTime.now());
        shop.setUpdateTime(LocalDateTime.now());
        save(shop);
        Long shopId = shop.getId();
        runAfterCommit(() -> {
            BloomFilterRegistry registry = bloomFilterRegistryProvider.getIfAvailable();
            if (registry != null) {
                registry.getOrCreate("shop").add(String.valueOf(shopId));
                shopBloomKnownNonEmpty = true;
            }
            updateShopGeoIndex(shop);
            writeShopCache(shop);
            if (searchSyncProducer != null) {
                searchSyncProducer.emitUpsert("SHOP", shopId);
            }
        });
        return shopId;
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateShop(Shop shop) {
        if (shop.getId() == null) {
            throw new BaseException(BaseCode.PARAMETER_ERROR, "商户ID不能为空");
        }
        Shop previous = getById(shop.getId());
        shop.setUpdateTime(LocalDateTime.now());
        updateById(shop);
        Long shopId = shop.getId();
        runAfterCommit(() -> {
            if (previous != null && previous.getTypeId() != null
                    && shop.getTypeId() != null && !previous.getTypeId().equals(shop.getTypeId())) {
                redisCache.zRemove(RedisKeyBuild.createRedisKey(RedisKeyManage.SHOP_GEO, previous.getTypeId()),
                        String.valueOf(shopId));
            }
            updateShopGeoIndex(shop);
            evictShopCache(shopId);
            if (cacheInvalidateProducer != null) {
                cacheInvalidateProducer.broadcastSync(null, shopId, "SHOP_UPDATE", 0L);
            }
            if (searchSyncProducer != null) {
                searchSyncProducer.emitUpsert("SHOP", shopId);
            }
        });
    }

    private void updateShopGeoIndex(Shop shop) {
        if (shop == null || shop.getId() == null || shop.getX() == null || shop.getY() == null) {
            return;
        }
        Point point = new Point(shop.getX(), shop.getY());
        if (shop.getTypeId() != null) {
            redisCache.geoAdd(RedisKeyBuild.createRedisKey(RedisKeyManage.SHOP_GEO, shop.getTypeId()),
                    point, String.valueOf(shop.getId()));
        }
        redisCache.geoAdd(RedisKeyBuild.createRedisKey(RedisKeyManage.SHOP_GEO, 0L),
                point, String.valueOf(shop.getId()));
    }

    private void runAfterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }
}
