package com.spotwave.core.search;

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
 * Kafka consumer applying near-real-time MySQL -> Elasticsearch incremental updates (U5).
 */
@Slf4j
@Component
public class SearchSyncConsumer extends AbstractConsumerHandler<SearchSyncMessage> {

    private final SearchProperties searchProperties;
    private final SpotWaveSearchService searchService;

    public SearchSyncConsumer(RedisCache redisCache,
                              KafkaTemplate<String, String> kafkaTemplate,
                              WaveMqConsumerProperties properties,
                              ObjectProvider<MeterRegistry> meterRegistryProvider,
                              SearchProperties searchProperties,
                              @Lazy SpotWaveSearchService searchService) {
        super(redisCache, kafkaTemplate, properties, meterRegistryProvider == null ? null : meterRegistryProvider.getIfAvailable());
        this.searchProperties = searchProperties;
        this.searchService = searchService;
    }

    @KafkaListener(
            topics = "${spotwave.search.es.sync-topic:spotwave-search-sync}",
            groupId = "spotwave-es-search-sync-group"
    )
    public void onSyncRecord(ConsumerRecord<String, String> record, Acknowledgment acknowledgment) {
        handleRecord(record, acknowledgment);
    }

    @Override
    protected Class<SearchSyncMessage> payloadType() {
        return SearchSyncMessage.class;
    }

    @Override
    protected String consumerGroup() {
        return "spotwave-es-search-sync-group";
    }

    @Override
    protected void doConsume(MessageExtend<SearchSyncMessage> message) {
        if (!searchProperties.isEnabled() || message.getBody() == null) {
            return;
        }
        SearchSyncMessage body = message.getBody();
        boolean ok = true;
        if ("SHOP".equalsIgnoreCase(body.getEntityType())) {
            ok = "DELETE".equalsIgnoreCase(body.getAction())
                    ? searchService.deleteShopDoc(body.getEntityId())
                    : searchService.syncShopById(body.getEntityId());
        } else if ("BLOG".equalsIgnoreCase(body.getEntityType())) {
            ok = "DELETE".equalsIgnoreCase(body.getAction())
                    ? searchService.deleteBlogDoc(body.getEntityId())
                    : searchService.syncBlogById(body.getEntityId());
        }
        if (!ok) {
            throw new IllegalStateException("Elasticsearch incremental sync failed for "
                    + body.getEntityType() + "#" + body.getEntityId() + " action=" + body.getAction());
        }
    }
}
