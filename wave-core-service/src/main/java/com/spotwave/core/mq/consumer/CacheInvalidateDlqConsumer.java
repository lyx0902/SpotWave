package com.spotwave.core.mq.consumer;

import com.spotwave.core.cache.SeckillVoucherLocalCache;
import com.spotwave.core.service.RollbackAlertService;
import com.spotwave.core.service.ShopService;
import com.spotwave.mq.common.constant.MqConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * Dead-letter consumer for failed cache invalidation broadcasts, forcing defensive local eviction.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CacheInvalidateDlqConsumer {

    private final SeckillVoucherLocalCache localCache;
    private final RollbackAlertService alertService;
    private ShopService shopService;

    @Autowired(required = false)
    public void setShopService(ShopService shopService) {
        this.shopService = shopService;
    }

    @KafkaListener(topics = MqConstants.TOPIC_CACHE_INVALIDATE_DLQ, groupId = "spotwave-cache-invalidate-dlq-group")
    public void onDeadLetter(ConsumerRecord<String, String> record, Acknowledgment acknowledgment) {
        try {
            log.warn("Received cache invalidation DLQ record key={}, clearing all local seckill and shop cache entries defensively",
                    record.key());
            localCache.evictAll();
            if (shopService != null) {
                shopService.evictAllLocalShops();
            }
            alertService.notifyReconcileDiscrepancy(0L, 0L, "Cache invalidate DLQ triggered defensive local cache flush");
        } finally {
            if (acknowledgment != null) {
                acknowledgment.acknowledge();
            }
        }
    }
}
