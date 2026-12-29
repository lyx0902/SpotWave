package com.spotwave.core.controller;

import com.spotwave.common.enums.BaseCode;
import com.spotwave.common.exception.BaseException;
import com.spotwave.common.result.ApiResult;
import com.spotwave.core.entity.Shop;
import com.spotwave.core.mapper.ShopMapper;
import com.spotwave.idgen.core.SnowflakeIdGenerator;
import com.spotwave.redis.ratelimit.annotation.WaveRateLimit;
import com.spotwave.redis.ratelimit.enums.RateLimitAlgorithm;
import com.spotwave.redis.ratelimit.enums.RateLimitDimension;
import com.spotwave.sharding.util.ShardingRouteCalculator;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@Tag(name = "系统诊断与压测探针")
@RestController
@RequestMapping("/test")
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "spotwave.test-endpoints", name = "enabled", havingValue = "true", matchIfMissing = true)
public class TestController {

    private final SnowflakeIdGenerator snowflakeIdGenerator;
    private final ShopMapper shopMapper;

    @Value("${spotwave.benchmark.no-cache-endpoint-enabled:false}")
    private boolean noCacheEndpointEnabled;

    @Operation(summary = "压测对照接口：绕过L1/L2缓存直查MySQL商户详情(U3)")
    @GetMapping("/shop-no-cache/{id}")
    public ApiResult<Shop> queryShopNoCache(@PathVariable("id") Long id) {
        if (!noCacheEndpointEnabled) {
            throw new BaseException(BaseCode.FORBIDDEN, "压测直查对照开关未启用");
        }
        Shop shop = shopMapper.selectById(id);
        if (shop == null) {
            throw new BaseException(BaseCode.SHOP_NOT_EXIST);
        }
        return ApiResult.ok(shop);
    }

    @Operation(summary = "健康与雪花ID生成探针")
    @GetMapping("/ping")
    public ApiResult<Map<String, Object>> ping() {
        long sampleId = snowflakeIdGenerator.nextId();
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("platform", "SpotWave");
        info.put("status", "UP");
        info.put("sampleSnowflakeId", String.valueOf(sampleId));
        info.put("datacenterId", snowflakeIdGenerator.getDatacenterId());
        info.put("workerId", snowflakeIdGenerator.getWorkerId());
        return ApiResult.ok(info);
    }

    @Operation(summary = "查询指定userId/voucherId/orderId对应的分库分表路由")
    @GetMapping("/shard-route")
    public ApiResult<Map<String, String>> shardRoute(
            @RequestParam("userId") Long userId,
            @RequestParam("voucherId") Long voucherId,
            @RequestParam(value = "orderId", required = false) Long orderId) {
        long resolvedOrderId = orderId == null ? snowflakeIdGenerator.nextId() : orderId;
        Map<String, String> route = new LinkedHashMap<>();
        route.put("userShard", ShardingRouteCalculator.resolveUserDbShard(userId) + "."
                + ShardingRouteCalculator.resolveUserTableShard(userId));
        route.put("orderShard", ShardingRouteCalculator.resolveOrderDbShard(userId) + "."
                + ShardingRouteCalculator.resolveOrderTableShard(voucherId));
        route.put("routerShard", ShardingRouteCalculator.resolveRouterDbShard(resolvedOrderId) + "."
                + ShardingRouteCalculator.resolveRouterTableShard(resolvedOrderId));
        return ApiResult.ok(route);
    }

    @Operation(summary = "限流框架压测验证接口")
    @WaveRateLimit(scene = "test_probe", dimension = RateLimitDimension.IP,
            algorithm = RateLimitAlgorithm.TOKEN_BUCKET, limit = 20, windowSeconds = 10, burstCapacity = 20, refillRatePerSecond = 10.0)
    @GetMapping("/rate-limit-probe")
    public ApiResult<String> rateLimitProbe() {
        return ApiResult.ok("ALLOWED");
    }
}
