package com.spotwave.core.mq.producer;

import com.spotwave.core.mq.message.CacheInvalidateMessage;
import com.spotwave.mq.common.constant.MqConstants;
import com.spotwave.mq.producer.config.WaveMqProducerProperties;
import com.spotwave.mq.producer.core.AbstractProducerHandler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

/**
 * Broadcasts Caffeine local cache invalidation events across cluster nodes via Kafka.
 */
@Slf4j
@Component
public class CacheInvalidateProducer extends AbstractProducerHandler<CacheInvalidateMessage> {

    public CacheInvalidateProducer(KafkaTemplate<String, String> kafkaTemplate,
                                   WaveMqProducerProperties properties) {
        super(kafkaTemplate, properties);
    }

    @Override
    public String topic() {
        return MqConstants.TOPIC_CACHE_INVALIDATE;
    }

    public void broadcastSync(Long voucherId, Long shopId, String reason, Long operatorId) {
        sendSync(String.valueOf(voucherId != null ? voucherId : shopId), CacheInvalidateMessage.builder()
                .voucherId(voucherId).shopId(shopId).reason(reason).operatorId(operatorId)
                .timestamp(System.currentTimeMillis()).build());
    }

    public void broadcastVoucherEvict(Long voucherId, Long shopId, String reason, Long operatorId) {
        CacheInvalidateMessage payload = CacheInvalidateMessage.builder()
                .voucherId(voucherId)
                .shopId(shopId)
                .reason(reason)
                .operatorId(operatorId)
                .timestamp(System.currentTimeMillis())
                .build();
        try {
            sendAsync(String.valueOf(voucherId), payload);
        } catch (Exception ex) {
            log.warn("Failed to broadcast cache invalidation for voucherId={}: {}", voucherId, ex.getMessage());
        }
    }
}
