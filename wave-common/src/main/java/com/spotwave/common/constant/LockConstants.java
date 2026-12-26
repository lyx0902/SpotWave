package com.spotwave.common.constant;

/**
 * Distributed lock naming and policy constants.
 */
public final class LockConstants {

    private LockConstants() {
    }

    public static final String LOCK_PREFIX = WaveConstants.REDIS_PREFIX + "lock:";
    public static final String LOCK_DELIMITER = ":";
    public static final long DEFAULT_WAIT_TIME_SECONDS = 10L;
    public static final long DEFAULT_LEASE_TIME_SECONDS = 30L;

    public static final String SHOP_CACHE_REBUILD = "shop_cache_rebuild";
    public static final String VOUCHER_STOCK_UPDATE = "voucher_stock_update";
    public static final String SECKILL_ORDER_CREATE = "seckill_order_create";
    public static final String SECKILL_ORDER_CANCEL = "seckill_order_cancel";
    public static final String RECONCILIATION_JOB = "reconciliation_job";
    public static final String VOUCHER_SUBSCRIBE_NOTIFY = "voucher_subscribe_notify";
    public static final String AUTO_ISSUE_VOUCHER = "auto_issue_voucher";
}
