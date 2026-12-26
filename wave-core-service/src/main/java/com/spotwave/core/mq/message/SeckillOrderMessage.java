package com.spotwave.core.mq.message;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * Kafka message payload for asynchronous sharded seckill order creation.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SeckillOrderMessage implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long orderId;
    private Long userId;
    private Long voucherId;
    private Long shopId;
    private String traceId;
    private Integer beforeQty;
    private Integer changeQty;
    private Integer afterQty;
    private Long createTimeMs;
}
