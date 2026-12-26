package com.spotwave.core.mq.consumer;

import com.spotwave.common.enums.SeckillOrderOperate;
import com.spotwave.core.mq.message.SeckillOrderMessage;
import com.spotwave.core.service.VoucherOrderService;
import com.spotwave.mq.common.constant.MqConstants;
import com.spotwave.mq.common.message.MessageExtend;
import com.spotwave.mq.consumer.config.WaveMqConsumerProperties;
import com.spotwave.mq.consumer.core.AbstractConsumerHandler;
import com.spotwave.redis.core.RedisCache;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Lazy;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * Idempotent Kafka consumer creating sharded seckill orders, router mappings, and reconciliation logs.
 * Triggers automatic Redis Lua rollback and alert escalation when persistence permanently fails.
 */
@Slf4j
@Component
public class SeckillOrderConsumer extends AbstractConsumerHandler<SeckillOrderMessage> {

    private final VoucherOrderService voucherOrderService;

    public SeckillOrderConsumer(RedisCache redisCache,
                                KafkaTemplate<String, String> kafkaTemplate,
                                WaveMqConsumerProperties properties,
                                ObjectProvider<MeterRegistry> meterRegistryProvider,
                                @Lazy VoucherOrderService voucherOrderService) {
        super(redisCache, kafkaTemplate, properties, meterRegistryProvider == null ? null : meterRegistryProvider.getIfAvailable());
        this.voucherOrderService = voucherOrderService;
    }

    @KafkaListener(topics = MqConstants.TOPIC_SECKILL_ORDER, groupId = "spotwave-seckill-order-group")
    public void onMessage(ConsumerRecord<String, String> record, Acknowledgment acknowledgment) {
        handleRecord(record, acknowledgment);
    }

    @Override
    protected Class<SeckillOrderMessage> payloadType() {
        return SeckillOrderMessage.class;
    }

    @Override
    protected String consumerGroup() {
        return "spotwave-seckill-order-group";
    }

    @Override
    protected void doConsume(MessageExtend<SeckillOrderMessage> message) {
        voucherOrderService.createShardedOrderFromMessage(message);
    }

    @Override
    protected void onDeadLetter(MessageExtend<SeckillOrderMessage> message, Exception cause) {
        super.onDeadLetter(message, cause);
        SeckillOrderMessage body = message.getBody();
        if (body != null) {
            voucherOrderService.rollbackFailedSeckillOrder(
                    body.getOrderId(),
                    body.getUserId(),
                    body.getVoucherId(),
                    body.getTraceId(),
                    SeckillOrderOperate.ROLLBACK_STOCK_AND_USER,
                    cause == null ? "Kafka order persistence exhausted retries" : cause.getMessage()
            );
        }
    }
}
