package com.spotwave.common.constant;

/**
 * Global business constants for SpotWave.
 */
public final class WaveConstants {

    private WaveConstants() {
    }

    public static final String BRAND_NAME = "SpotWave";
    public static final String REDIS_PREFIX = "spotwave:";
    public static final String USER_NICK_NAME_PREFIX = "wave_";
    public static final String AUTHORIZATION_HEADER = "authorization";
    public static final int DEFAULT_PAGE_SIZE = 10;
    public static final int MAX_PAGE_SIZE = 50;
    public static final int MIN_MEMBER_LEVEL = 0;
    public static final int MAX_MEMBER_LEVEL = 9;
    public static final long LOGIN_CODE_TTL_MINUTES = 5L;
    public static final long LOGIN_USER_TTL_MINUTES = 30L;
    public static final long CACHE_NULL_TTL_MINUTES = 2L;
    public static final long CACHE_SHOP_TTL_MINUTES = 30L;
    public static final int TOP_BUYER_RETENTION_DAYS = 14;
    public static final long PRE_SALE_REMINDER_LEAD_SECONDS = 120L;
}
