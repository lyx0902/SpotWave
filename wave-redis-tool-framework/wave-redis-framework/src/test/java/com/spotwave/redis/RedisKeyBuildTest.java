package com.spotwave.redis;

import com.spotwave.redis.core.RedisKeyBuild;
import com.spotwave.redis.core.RedisKeyManage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RedisKeyBuildTest {

    @Test
    void everyManagedKeyMustStartWithSpotWavePrefix() {
        for (RedisKeyManage key : RedisKeyManage.values()) {
            assertTrue(key.getPattern().startsWith("spotwave:"), "Missing spotwave: prefix for " + key.name());
        }
        RedisKeyBuild built = RedisKeyBuild.createRedisKey(RedisKeyManage.SHOP_TOP_BUYER_DAILY, 101L, "20261226");
        assertEquals("spotwave:ops:shop:top_buyer:101:20261226", built.getRelKey());
    }
}
