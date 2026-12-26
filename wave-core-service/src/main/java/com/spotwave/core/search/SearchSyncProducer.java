package com.spotwave.core.search;

import com.spotwave.mq.producer.config.WaveMqProducerProperties;
import com.spotwave.mq.producer.core.AbstractProducerHandler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

/**
 * Kafka producer emitting near-real-time shop and blog mutation events for ES indexing (U5).
 */
@Slf4j
@Component
public class SearchSyncProducer extends AbstractProducerHandler<SearchSyncMessage> {

    private final SearchProperties searchProperties;

    public SearchSyncProducer(KafkaTemplate<String, String> kafkaTemplate,
                              WaveMqProducerProperties properties,
                              SearchProperties searchProperties) {
        super(kafkaTemplate, properties);
        this.searchProperties = searchProperties;
    }

    @Override
    public String topic() {
        return searchProperties.getSyncTopic();
    }

    public void emitUpsert(String entityType, Long entityId) {
        if (!searchProperties.isEnabled() || entityId == null) {
            return;
        }
        try {
            sendAsync(entityType + ":" + entityId, SearchSyncMessage.builder()
                    .entityType(entityType)
                    .action("UPSERT")
                    .entityId(entityId)
                    .timestamp(System.currentTimeMillis())
                    .build());
        } catch (Exception ex) {
            log.warn("Failed to emit ES sync event for {}:{}: {}", entityType, entityId, ex.getMessage());
        }
    }

    public void emitDelete(String entityType, Long entityId) {
        if (!searchProperties.isEnabled() || entityId == null) {
            return;
        }
        try {
            sendAsync(entityType + ":" + entityId, SearchSyncMessage.builder()
                    .entityType(entityType)
                    .action("DELETE")
                    .entityId(entityId)
                    .timestamp(System.currentTimeMillis())
                    .build());
        } catch (Exception ex) {
            log.warn("Failed to emit ES delete event for {}:{}: {}", entityType, entityId, ex.getMessage());
        }
    }
}
