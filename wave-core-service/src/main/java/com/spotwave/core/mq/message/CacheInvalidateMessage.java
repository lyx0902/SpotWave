package com.spotwave.core.mq.message;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * Kafka broadcast message payload for cluster-wide Caffeine local cache invalidation.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CacheInvalidateMessage implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long voucherId;
    private Long shopId;
    private String reason;
    private Long operatorId;
    private Long timestamp;
}
