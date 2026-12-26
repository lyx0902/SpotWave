package com.spotwave.mq.common.message;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Unified SpotWave Kafka message envelope carrying a globally unique {@code messageId},
 * business routing key, creation timestamp, retry telemetry, and generic payload.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MessageExtend<T> implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private String messageId;
    private String topic;
    private String businessKey;
    private String tag;
    private Long timestamp;
    private Integer retryCount;
    private String source;
    private Map<String, String> headers;
    private T body;

    public static <T> MessageExtend<T> of(String topic, String businessKey, T body) {
        return MessageExtend.<T>builder()
                .messageId(UUID.randomUUID().toString())
                .topic(topic)
                .businessKey(businessKey)
                .timestamp(System.currentTimeMillis())
                .retryCount(0)
                .source("spotwave")
                .headers(new HashMap<>())
                .body(body)
                .build();
    }

    public MessageExtend<T> putHeader(String key, String value) {
        if (this.headers == null) {
            this.headers = new HashMap<>();
        }
        this.headers.put(key, value);
        return this;
    }

    public String ensureMessageId() {
        if (this.messageId == null || this.messageId.isBlank()) {
            this.messageId = UUID.randomUUID().toString();
        }
        if (this.timestamp == null) {
            this.timestamp = System.currentTimeMillis();
        }
        if (this.retryCount == null) {
            this.retryCount = 0;
        }
        return this.messageId;
    }
}
