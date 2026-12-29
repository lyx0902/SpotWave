package com.spotwave.core.init;

import com.spotwave.core.entity.Shop;
import com.spotwave.core.mapper.ShopMapper;
import com.spotwave.core.service.ShopService;
import com.spotwave.core.service.ShopTypeService;
import com.spotwave.redis.core.RedisCache;
import com.spotwave.redis.core.RedisKeyBuild;
import com.spotwave.redis.core.RedisKeyManage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Startup initializer synchronizing shop categories, merchant detail caches, and Redis GEO spatial indices.
 */
@Slf4j
@Order(20)
@Component
@RequiredArgsConstructor
public class CacheSyncAndCleanupInit implements ApplicationRunner {

    private final ShopMapper shopMapper;
    private final ShopService shopService;
    private final ShopTypeService shopTypeService;
    private final RedisCache redisCache;

    @Value("${spotwave.init.enabled:true}")
    private boolean initEnabled;

    @Override
    public void run(ApplicationArguments args) {
        if (!initEnabled) {
            return;
        }
        try {
            shopTypeService.evictTypeListCache();
            shopTypeService.queryTypeList();

            List<Shop> shops = shopMapper.selectList(null);
            Map<Long, List<Shop>> byType = shops.stream()
                    .filter(s -> s.getTypeId() != null && s.getX() != null && s.getY() != null)
                    .collect(Collectors.groupingBy(Shop::getTypeId));

            byType.forEach((typeId, list) -> {
                RedisKeyBuild geoKey = RedisKeyBuild.createRedisKey(RedisKeyManage.SHOP_GEO, typeId);
                List<RedisGeoCommands.GeoLocation<String>> locations = list.stream()
                        .map(s -> new RedisGeoCommands.GeoLocation<>(String.valueOf(s.getId()), new Point(s.getX(), s.getY())))
                        .toList();
                redisCache.geoAdd(geoKey, locations);
            });

            // Also populate all-category GEO index (typeId = 0) so "全部分类 + 附近距离(GEO)" works seamlessly
            List<RedisGeoCommands.GeoLocation<String>> allLocations = shops.stream()
                    .filter(s -> s.getX() != null && s.getY() != null)
                    .map(s -> new RedisGeoCommands.GeoLocation<>(String.valueOf(s.getId()), new Point(s.getX(), s.getY())))
                    .toList();
            if (!allLocations.isEmpty()) {
                redisCache.geoAdd(RedisKeyBuild.createRedisKey(RedisKeyManage.SHOP_GEO, 0L), allLocations);
            }

            shops.forEach(shopService::writeShopCache);
            log.info("SpotWave CacheSyncAndCleanupInit completed: warmed {} shops across {} GEO categories",
                    shops.size(), byType.size());
        } catch (Exception ex) {
            log.warn("CacheSyncAndCleanupInit skipped due to infrastructure unavailability: {}", ex.getMessage());
        }
    }
}
