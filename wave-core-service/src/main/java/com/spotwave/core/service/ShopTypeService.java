package com.spotwave.core.service;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.spotwave.core.entity.ShopType;
import com.spotwave.core.mapper.ShopTypeMapper;
import com.spotwave.redis.core.RedisCache;
import com.spotwave.redis.core.RedisKeyBuild;
import com.spotwave.redis.core.RedisKeyManage;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Merchant category service backed by Redis cache.
 */
@Service
@RequiredArgsConstructor
public class ShopTypeService extends ServiceImpl<ShopTypeMapper, ShopType> {

    private final RedisCache redisCache;

    public List<ShopType> queryTypeList() {
        RedisKeyBuild cacheKey = RedisKeyBuild.createRedisKey(RedisKeyManage.SHOP_TYPE_LIST);
        List<ShopType> cached = redisCache.getJsonList(cacheKey, ShopType.class);
        if (cached != null && !cached.isEmpty()) {
            return cached;
        }
        List<ShopType> list = lambdaQuery().orderByAsc(ShopType::getSort).list();
        if (!list.isEmpty()) {
            redisCache.setJson(cacheKey, list, 60L, TimeUnit.MINUTES);
        }
        return list;
    }

    public void evictTypeListCache() {
        redisCache.delete(RedisKeyBuild.createRedisKey(RedisKeyManage.SHOP_TYPE_LIST));
    }
}
