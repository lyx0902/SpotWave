package com.spotwave.core.mq.consumer;

import com.spotwave.core.cache.SeckillVoucherLocalCache;
import com.spotwave.core.mq.message.CacheInvalidateMessage;
import com.spotwave.core.service.ShopService;
import com.spotwave.mq.common.constant.MqConstants;
import com.spotwave.mq.common.message.MessageExtend;
import com.spotwave.mq.consumer.config.WaveMqConsumerProperties;
import com.spotwave.mq.consumer.core.AbstractConsumerHandler;
import com.spotwave.redis.core.RedisCache;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * Kafka consumer evicting local Caffeine caches upon cluster invalidation broadcasts.
 */
@Slf4j
@Component
public class CacheInvalidateConsumer extends AbstractConsumerHandler<CacheInvalidateMessage> {

    private final SeckillVoucherLocalCache localCache;
    private final ShopService shopService;
    private final String nodeGroup = "spotwave-cache-invalidate-" + java.util.UUID.randomUUID();

    public CacheInvalidateConsumer(RedisCache redisCache,
                                   KafkaTemplate<String, String> kafkaTemplate,
                                   WaveMqConsumerProperties properties,
                                   ObjectProvider<MeterRegistry> meterRegistryProvider,
                                   SeckillVoucherLocalCache localCache,
                                   ShopService shopService) {
        super(redisCache, kafkaTemplate, properties, meterRegistryProvider == null ? null : meterRegistryProvider.getIfAvailable());
        this.localCache = localCache;
        this.shopService = shopService;
    }

    @KafkaListener(
            topics = MqConstants.TOPIC_CACHE_INVALIDATE,
            groupId = "spotwave-cache-invalidate-group-#{T(java.util.UUID).randomUUID().toString().substring(0,8)}",
            properties = {"auto.offset.reset=latest"}
    )
    public void onMessage(ConsumerRecord<String, String> record, Acknowledgment acknowledgment) {
        handleRecord(record, acknowledgment);
    }

    @Override
    protected Class<CacheInvalidateMessage> payloadType() {
        return CacheInvalidateMessage.class;
    }

    @Override
    protected String consumerGroup() {
        return nodeGroup;
    }

    @Override
    protected void doConsume(MessageExtend<CacheInvalidateMessage> message) {
        CacheInvalidateMessage body = message.getBody();
        if (body == null) {
            return;
        }
        if (body.getVoucherId() != null) {
            localCache.evict(body.getVoucherId());
        }
        if (body.getShopId() != null) {
            shopService.evictLocalShop(body.getShopId());
        }
        log.info("Processed cache invalidation broadcast: voucherId={}, shopId={}, reason={}",
                body.getVoucherId(), body.getShopId(), body.getReason());
    }
}
