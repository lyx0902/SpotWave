package com.spotwave.common.util;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * Date and time utility methods tailored for SpotWave seckill windows and daily keys.
 */
public final class DateUtils {

    public static final ZoneId DEFAULT_ZONE = ZoneId.of("Asia/Shanghai");
    public static final DateTimeFormatter DATE_COMPACT_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMdd");
    public static final DateTimeFormatter YEAR_MONTH_FORMATTER = DateTimeFormatter.ofPattern("yyyyMM");
    public static final DateTimeFormatter DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private DateUtils() {
    }

    public static LocalDateTime now() {
        return LocalDateTime.now(DEFAULT_ZONE);
    }

    public static long currentEpochSecond() {
        return Instant.now().getEpochSecond();
    }

    public static long currentEpochMilli() {
        return System.currentTimeMillis();
    }

    public static long toEpochSecond(LocalDateTime dateTime) {
        if (dateTime == null) {
            return 0L;
        }
        return dateTime.atZone(DEFAULT_ZONE).toEpochSecond();
    }

    public static long toEpochMilli(LocalDateTime dateTime) {
        if (dateTime == null) {
            return 0L;
        }
        return dateTime.atZone(DEFAULT_ZONE).toInstant().toEpochMilli();
    }

    public static LocalDateTime fromEpochSecond(long epochSecond) {
        return LocalDateTime.ofInstant(Instant.ofEpochSecond(epochSecond), DEFAULT_ZONE);
    }

    public static LocalDateTime fromEpochMilli(long epochMilli) {
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMilli), DEFAULT_ZONE);
    }

    public static String formatCompactDate(LocalDate date) {
        return (date == null ? LocalDate.now(DEFAULT_ZONE) : date).format(DATE_COMPACT_FORMATTER);
    }

    public static String formatTodayCompact() {
        return formatCompactDate(LocalDate.now(DEFAULT_ZONE));
    }

    public static String formatYearMonth(LocalDateTime dateTime) {
        return (dateTime == null ? now() : dateTime).format(YEAR_MONTH_FORMATTER);
    }

    public static String formatDateTime(LocalDateTime dateTime) {
        return dateTime == null ? "" : dateTime.format(DATE_TIME_FORMATTER);
    }

    public static LocalDateTime parseDateTime(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        return LocalDateTime.parse(text.trim(), DATE_TIME_FORMATTER);
    }

    /**
     * Computes remaining seconds until target time, clamped to at least minSeconds.
     */
    public static long secondsUntil(LocalDateTime target, long minSeconds) {
        if (target == null) {
            return minSeconds;
        }
        long diff = Duration.between(now(), target).getSeconds();
        return Math.max(diff, minSeconds);
    }
}
