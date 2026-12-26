package com.spotwave.core.controller;

import com.spotwave.common.result.ApiResult;
import com.spotwave.idgen.core.SnowflakeIdGenerator;
import com.spotwave.redis.ratelimit.annotation.WaveRateLimit;
import com.spotwave.redis.ratelimit.enums.RateLimitAlgorithm;
import com.spotwave.redis.ratelimit.enums.RateLimitDimension;
import com.spotwave.sharding.util.ShardingRouteCalculator;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@Tag(name = "系统诊断与压测探针")
@RestController
@RequestMapping("/test")
@RequiredArgsConstructor
public class TestController {

    private final SnowflakeIdGenerator snowflakeIdGenerator;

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
