package com.spotwave.core.service;

import com.alibaba.fastjson2.JSON;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.spotwave.common.enums.SeckillOrderOperate;
import com.spotwave.core.entity.RollbackFailureLog;
import com.spotwave.core.mapper.RollbackFailureLogMapper;
import com.spotwave.idgen.core.SnowflakeIdGenerator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Broadcast audit persistence service for failed seckill cache rollbacks requiring compensation or alerts.
 */
@Service
@RequiredArgsConstructor
public class RollbackFailureLogService extends ServiceImpl<RollbackFailureLogMapper, RollbackFailureLog> {

    private final SnowflakeIdGenerator snowflakeIdGenerator;

    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public RollbackFailureLog recordFailure(Long orderId,
                                            Long userId,
                                            Long voucherId,
                                            String traceId,
                                            SeckillOrderOperate operate,
                                            String reason,
                                            Map<String, Object> context) {
        RollbackFailureLog failureLog = RollbackFailureLog.builder()
                .id(snowflakeIdGenerator.nextId())
                .orderId(orderId == null ? 0L : orderId)
                .userId(userId == null ? 0L : userId)
                .voucherId(voucherId == null ? 0L : voucherId)
                .traceId(traceId == null ? "" : traceId)
                .operateType(operate == null ? SeckillOrderOperate.ROLLBACK_STOCK_AND_USER.getCode() : operate.getCode())
                .reason(reason == null ? "Unknown rollback failure" : reason.substring(0, Math.min(reason.length(), 500)))
                .payload(context == null ? "{}" : JSON.toJSONString(context))
                .retryCount(0)
                .alertSent(1)
                .status(0)
                .createTime(LocalDateTime.now())
                .updateTime(LocalDateTime.now())
                .build();
        save(failureLog);
        return failureLog;
    }

    public List<RollbackFailureLog> listPendingFailures() {
        return lambdaQuery()
                .eq(RollbackFailureLog::getStatus, 0)
                .orderByDesc(RollbackFailureLog::getCreateTime)
                .list();
    }

    public boolean markCompensated(Long id) {
        return lambdaUpdate()
                .set(RollbackFailureLog::getStatus, 1)
                .set(RollbackFailureLog::getUpdateTime, LocalDateTime.now())
                .eq(RollbackFailureLog::getId, id)
                .update();
    }

    public boolean markCompensatedByOrderId(Long orderId) {
        if (orderId == null) {
            return false;
        }
        return lambdaUpdate()
                .set(RollbackFailureLog::getStatus, 1)
                .set(RollbackFailureLog::getUpdateTime, LocalDateTime.now())
                .eq(RollbackFailureLog::getOrderId, orderId)
                .eq(RollbackFailureLog::getStatus, 0)
                .update();
    }
}
