package com.spotwave.core.delay;

import com.alibaba.fastjson2.JSON;
import com.spotwave.common.util.DateUtils;
import com.spotwave.core.entity.UserInfo;
import com.spotwave.core.service.ShopTopBuyerService;
import com.spotwave.core.service.UserInfoService;
import com.spotwave.parameter.dto.SeckillReminderMessageDto;
import com.spotwave.redis.core.RedisCache;
import com.spotwave.redis.core.RedisKeyBuild;
import com.spotwave.redis.core.RedisKeyManage;
import com.spotwave.redisson.delay.core.ConsumerTask;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Partitioned Redisson delay queue consumer firing pre-sale 2-minute reminders
 * to qualified member-tier users and shop daily Top buyers, with per-voucher dedup and daily frequency cap.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SeckillReminderConsumerTask implements ConsumerTask {

    public static final String TOPIC = "seckill_pre_sale_reminder";

    private final RedisCache redisCache;
    private final UserInfoService userInfoService;
    private final ShopTopBuyerService shopTopBuyerService;

    @Value("${spotwave.ops.reminder-daily-max-per-user:5}")
    private int dailyMaxPerUser;

    private final List<String> dispatchedLog = new CopyOnWriteArrayList<>();

    @Override
    public String topic() {
        return TOPIC;
    }

    @Override
    public void execute(String content) {
        if (content == null || content.isBlank()) {
            return;
        }
        SeckillReminderMessageDto reminder = JSON.parseObject(content, SeckillReminderMessageDto.class);
        if (reminder == null || reminder.getVoucherId() == null) {
            return;
        }
        dispatchReminder(reminder);
    }

    public int dispatchReminder(SeckillReminderMessageDto reminder) {
        Set<Long> candidateUsers = new LinkedHashSet<>();
        if (reminder.getTargetUserIds() != null) {
            candidateUsers.addAll(reminder.getTargetUserIds());
        }
        int topLimit = reminder.getTopBuyerLimit() == null || reminder.getTopBuyerLimit() <= 0
                ? 20
                : reminder.getTopBuyerLimit();
        if (reminder.getShopId() != null) {
            candidateUsers.addAll(shopTopBuyerService.queryTopBuyerUserIds(reminder.getShopId(), null, topLimit));
        }

        // Also include eligible member-tier users when explicit list is small
        if (candidateUsers.size() < topLimit) {
            int minLevel = reminder.getMinLevel() == null ? 0 : reminder.getMinLevel();
            List<UserInfo> eligible = userInfoService.lambdaQuery()
                    .ge(UserInfo::getLevel, minLevel)
                    .orderByDesc(UserInfo::getLevel)
                    .last("LIMIT " + topLimit)
                    .list();
            for (UserInfo info : eligible) {
                if (isLevelEligible(info.getLevel(), reminder.getMinLevel(), reminder.getAllowedLevels())) {
                    candidateUsers.add(info.getUserId());
                }
            }
        }

        String today = DateUtils.formatTodayCompact();
        int maxCap = Math.max(1, dailyMaxPerUser <= 0 ? 5 : dailyMaxPerUser);
        int sentCount = 0;

        for (Long userId : candidateUsers) {
            int level = userInfoService.getMemberLevel(userId);
            if (!isLevelEligible(level, reminder.getMinLevel(), reminder.getAllowedLevels())) {
                continue;
            }
            // 1. Per-(voucher, user) deduplication guard
            RedisKeyBuild dedupKey = RedisKeyBuild.createRedisKey(
                    RedisKeyManage.REMINDER_SENT_DEDUP, reminder.getVoucherId(), userId
            );
            Boolean firstDispatch = redisCache.setIfAbsent(dedupKey, "1", 24L, TimeUnit.HOURS);
            if (!Boolean.TRUE.equals(firstDispatch)) {
                continue;
            }

            // 2. Per-user daily frequency cap
            RedisKeyBuild freqKey = RedisKeyBuild.createRedisKey(
                    RedisKeyManage.REMINDER_USER_FREQ, userId, today
            );
            Long dailySent = redisCache.increment(freqKey, 1L);
            if (dailySent != null && dailySent == 1L) {
                redisCache.expire(freqKey, 24L, TimeUnit.HOURS);
            }
            if (dailySent != null && dailySent > maxCap) {
                log.debug("Skipped pre-sale reminder for userId={} due to daily frequency cap ({}/{})",
                        userId, dailySent, maxCap);
                continue;
            }

            String notice = String.format("【SpotWave开抢提醒】「%s」的秒杀券「%s」将在2分钟后开抢（%s），祝您抢购顺利！",
                    reminder.getShopName() == null ? "精选商户" : reminder.getShopName(),
                    reminder.getVoucherTitle(),
                    DateUtils.formatDateTime(reminder.getBeginTime()));
            dispatchedLog.add("userId=" + userId + " | voucherId=" + reminder.getVoucherId() + " | " + notice);
            if (dispatchedLog.size() > 500) {
                dispatchedLog.remove(0);
            }
            sentCount++;
        }

        log.info("Pre-sale 2-min reminder dispatched: voucherId={}, candidates={}, delivered={}",
                reminder.getVoucherId(), candidateUsers.size(), sentCount);
        return sentCount;
    }

    public boolean isLevelEligible(Integer userLevel, Integer minLevel, String allowedLevels) {
        int actual = userLevel == null ? 0 : userLevel;
        int floor = minLevel == null ? 0 : minLevel;
        if (actual < floor) {
            return false;
        }
        if (allowedLevels == null || allowedLevels.isBlank()) {
            return true;
        }
        Set<Integer> allowedSet = Arrays.stream(allowedLevels.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(Integer::valueOf)
                .collect(Collectors.toSet());
        return allowedSet.isEmpty() || allowedSet.contains(actual);
    }

    public List<String> getRecentDispatches() {
        return Collections.unmodifiableList(new ArrayList<>(dispatchedLog));
    }
}
