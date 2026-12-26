package com.spotwave.common.constant;

/**
 * Idempotency and repeat-execution guard constants.
 */
public final class RepeatExecuteLimitConstants {

    private RepeatExecuteLimitConstants() {
    }

    public static final String REPEAT_PREFIX = WaveConstants.REDIS_PREFIX + "repeat_limit:";
    public static final long DEFAULT_DURATION_SECONDS = 5L;
    public static final String SECKILL_ORDER = "seckill_order";
    public static final String ORDER_CANCEL = "order_cancel";
    public static final String VOUCHER_SUBSCRIBE = "voucher_subscribe";
    public static final String VOUCHER_PUBLISH = "voucher_publish";
    public static final String REMINDER_DISPATCH = "reminder_dispatch";
    public static final String MQ_CONSUME_DEDUP = "mq_consume_dedup";
}
