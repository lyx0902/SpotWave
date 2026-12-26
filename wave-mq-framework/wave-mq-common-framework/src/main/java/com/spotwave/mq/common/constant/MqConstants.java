package com.spotwave.mq.common.constant;

/**
 * Kafka topic and reliability constants for SpotWave.
 */
public final class MqConstants {

    private MqConstants() {
    }

    public static final String TOPIC_SECKILL_ORDER = "spotwave-seckill-order";
    public static final String TOPIC_SECKILL_ORDER_DLQ = "spotwave-seckill-order.dlq";
    public static final String TOPIC_CACHE_INVALIDATE = "spotwave-cache-invalidate";
    public static final String TOPIC_CACHE_INVALIDATE_DLQ = "spotwave-cache-invalidate.dlq";
    public static final String TOPIC_VOUCHER_SUBSCRIBE_NOTIFY = "spotwave-voucher-subscribe-notify";
    public static final String TOPIC_VOUCHER_SUBSCRIBE_NOTIFY_DLQ = "spotwave-voucher-subscribe-notify.dlq";

    public static final String DLQ_SUFFIX = ".dlq";
    public static final int DEFAULT_MAX_RETRIES = 3;
    public static final long DEFAULT_INITIAL_BACKOFF_MS = 100L;
    public static final long DEFAULT_DEDUP_TTL_SECONDS = 86_400L;
}
