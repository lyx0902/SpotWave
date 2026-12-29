package com.spotwave.core.service;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.spotwave.core.entity.VoucherOrderRouter;
import com.spotwave.core.mapper.VoucherOrderRouterMapper;
import com.spotwave.idgen.core.SnowflakeIdGenerator;
import com.spotwave.parameter.vo.OrderRouterVo;
import com.spotwave.sharding.util.ShardingRouteCalculator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * Order sharding router mapping service resolving orderId -> (userId, voucherId) for direct order lookup.
 */
@Service
@RequiredArgsConstructor
public class VoucherOrderRouterService extends ServiceImpl<VoucherOrderRouterMapper, VoucherOrderRouter> {

    private final SnowflakeIdGenerator snowflakeIdGenerator;

    public VoucherOrderRouter createRoute(Long orderId, Long userId, Long voucherId) {
        VoucherOrderRouter router = VoucherOrderRouter.builder()
                .id(snowflakeIdGenerator.nextId())
                .orderId(orderId)
                .userId(userId)
                .voucherId(voucherId)
                .createTime(LocalDateTime.now())
                .build();
        save(router);
        return router;
    }

    public VoucherOrderRouter findByOrderId(Long orderId) {
        if (orderId == null) {
            return null;
        }
        VoucherOrderRouter route = lambdaQuery().eq(VoucherOrderRouter::getOrderId, orderId).one();
        if (route != null && (route.getUserId() == null || route.getVoucherId() == null)) {
            throw new IllegalStateException("Incomplete shard route for order " + orderId);
        }
        return route;
    }

    public OrderRouterVo toRouterVo(VoucherOrderRouter router) {
        if (router == null) {
            return null;
        }
        return OrderRouterVo.builder()
                .orderId(router.getOrderId())
                .userId(router.getUserId())
                .voucherId(router.getVoucherId())
                .orderDbShard(ShardingRouteCalculator.resolveOrderDbShard(router.getUserId()))
                .orderTableShard(ShardingRouteCalculator.resolveOrderTableShard(router.getVoucherId()))
                .createTime(router.getCreateTime())
                .build();
    }
}
