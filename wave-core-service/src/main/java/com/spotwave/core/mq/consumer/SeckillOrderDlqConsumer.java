package com.spotwave.core.mq.consumer;

import com.spotwave.common.enums.SeckillOrderOperate;
import com.spotwave.core.mq.message.SeckillOrderMessage;
import com.spotwave.core.service.RollbackAlertService;
import com.spotwave.core.service.VoucherOrderService;
import com.spotwave.mq.common.codec.MessageJsonCodec;
import com.spotwave.mq.common.constant.MqConstants;
import com.spotwave.mq.common.message.MessageExtend;
import com.spotwave.redis.core.RedisCache;
import com.spotwave.redis.core.RedisKeyBuild;
import com.spotwave.redis.core.RedisKeyManage;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * Dead-letter consumer for seckill order topic performing idempotent rollback verification and alert visibility.
 * Avoids double-rollback when {@link SeckillOrderConsumer#onDeadLetter} already wrote the {@code :rollback} trace.
 */
@Slf4j
@Component
public class SeckillOrderDlqConsumer {

    private final VoucherOrderService voucherOrderService;
    private final RollbackAlertService alertService;
    private RedisCache redisCache;

    public SeckillOrderDlqConsumer(@Lazy VoucherOrderService voucherOrderService,
                                   RollbackAlertService alertService) {
        this.voucherOrderService = voucherOrderService;
        this.alertService = alertService;
    }

    @Autowired(required = false)
    public void setRedisCache(RedisCache redisCache) {
        this.redisCache = redisCache;
    }

    @KafkaListener(topics = MqConstants.TOPIC_SECKILL_ORDER_DLQ, groupId = "spotwave-seckill-order-dlq-group")
    public void onDeadLetter(ConsumerRecord<String, String> record, Acknowledgment acknowledgment) {
        MessageExtend<SeckillOrderMessage> envelope =
                MessageJsonCodec.deserialize(record.value(), SeckillOrderMessage.class);
        SeckillOrderMessage body = envelope == null ? null : envelope.getBody();
        if (body != null && body.getOrderId() != null && body.getVoucherId() != null) {
            boolean alreadyRolledBack = false;
            if (redisCache != null) {
                RedisKeyBuild traceKey = RedisKeyBuild.createRedisKey(
                        RedisKeyManage.SECKILL_TRACE_LOG, body.getVoucherId()
                );
                Object existing = redisCache.hGet(traceKey, body.getOrderId() + ":rollback");
                alreadyRolledBack = existing != null;
            }
            if (!alreadyRolledBack) {
                boolean hasOtherActive = body.getUserId() != null
                        && voucherOrderService.hasActiveOrder(body.getUserId(), body.getVoucherId());
                SeckillOrderOperate operate = hasOtherActive
                        ? SeckillOrderOperate.ROLLBACK_STOCK_ONLY
                        : SeckillOrderOperate.ROLLBACK_STOCK_AND_USER;
                log.error("Processing seckill order DLQ record without prior rollback trace: orderId={}, operate={}",
                        body.getOrderId(), operate);
                voucherOrderService.rollbackFailedSeckillOrder(
                        body.getOrderId(), body.getUserId(), body.getVoucherId(), body.getTraceId(),
                        operate, "DLQ defensive rollback"
                );
            } else {
                log.warn("DLQ record already rolled back by primary consumer onDeadLetter: orderId={}, voucherId={}",
                        body.getOrderId(), body.getVoucherId());
            }
            alertService.notifyReconcileDiscrepancy(
                    body.getVoucherId(), body.getOrderId(),
                    alreadyRolledBack
                            ? "Seckill order entered DLQ (rollback already verified)"
                            : "Seckill order entered DLQ and triggered defensive rollback"
            );
        }
        if (acknowledgment != null) {
            acknowledgment.acknowledge();
        }
    }
}
