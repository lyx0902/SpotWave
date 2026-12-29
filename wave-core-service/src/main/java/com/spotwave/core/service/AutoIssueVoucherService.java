package com.spotwave.core.service;

import com.alibaba.fastjson2.JSON;
import com.spotwave.common.constant.WaveConstants;
import com.spotwave.common.enums.BaseCode;
import com.spotwave.common.enums.SubscribeStatus;
import com.spotwave.common.exception.BaseException;
import com.spotwave.common.util.DateUtils;
import com.spotwave.core.delay.SeckillReminderConsumerTask;
import com.spotwave.core.entity.SeckillVoucher;
import com.spotwave.core.entity.Shop;
import com.spotwave.core.entity.Voucher;
import com.spotwave.core.mapper.SeckillVoucherMapper;
import com.spotwave.core.mapper.ShopMapper;
import com.spotwave.core.mapper.VoucherMapper;
import com.spotwave.parameter.dto.SeckillReminderMessageDto;
import com.spotwave.parameter.dto.VoucherBatchSubscribeDto;
import com.spotwave.parameter.dto.VoucherSubscribeDto;
import com.spotwave.parameter.vo.VoucherSubscribeStatusVo;
import com.spotwave.redis.core.RedisCache;
import com.spotwave.redis.core.RedisKeyBuild;
import com.spotwave.redis.core.RedisKeyManage;
import com.spotwave.redisson.delay.core.DelayQueueContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Operational automation service handling:
 * 1) Sold-out voucher restock arrival subscriptions & automatic subscriber wake-up on restock / order cancel;
 * 2) Scheduling pre-sale 2-minute delayed reminder tasks via partitioned Redisson delay queues.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AutoIssueVoucherService {

    private final RedisCache redisCache;
    private final VoucherMapper voucherMapper;
    private final SeckillVoucherMapper seckillVoucherMapper;
    private final ShopMapper shopMapper;
    private final ObjectProvider<DelayQueueContext> delayQueueContextProvider;

    private static final int MAX_NOTIFICATION_FEED_SIZE = 500;

    private final ConcurrentLinkedDeque<String> restockNotificationFeed = new ConcurrentLinkedDeque<>();
    private final AtomicInteger restockFeedSize = new AtomicInteger(0);

    /**
     * Subscribes a user to a sold-out voucher's restock reminder queue.
     */
    public VoucherSubscribeStatusVo subscribe(Long userId, VoucherSubscribeDto dto) {
        Long voucherId = dto.getVoucherId();
        SeckillVoucher sv = seckillVoucherMapper.selectById(voucherId);
        if (sv == null) {
            throw new BaseException(BaseCode.VOUCHER_NOT_EXIST);
        }
        Integer liveStock = resolveLiveStock(voucherId, sv);
        if (liveStock > 0) {
            throw new BaseException(BaseCode.VOUCHER_NOT_SOLD_OUT);
        }

        RedisKeyBuild queueKey = RedisKeyBuild.createRedisKey(RedisKeyManage.VOUCHER_SUBSCRIBE_USERS, voucherId);
        RedisKeyBuild detailKey = RedisKeyBuild.createRedisKey(RedisKeyManage.VOUCHER_SUBSCRIBE_DETAIL, voucherId, userId);
        RedisKeyBuild userSubsKey = RedisKeyBuild.createRedisKey(RedisKeyManage.VOUCHER_USER_SUBSCRIPTIONS, userId);

        LocalDateTime now = DateUtils.now();
        String channel = (dto.getChannel() == null || dto.getChannel().isBlank()) ? "SITE_INBOX" : dto.getChannel();

        redisCache.zAdd(queueKey, String.valueOf(userId), System.currentTimeMillis());
        redisCache.expire(queueKey, 30L, TimeUnit.DAYS);

        Map<String, String> meta = new HashMap<>();
        meta.put("status", String.valueOf(SubscribeStatus.SUBSCRIBED.getCode()));
        meta.put("channel", channel);
        meta.put("subscribeTime", DateUtils.formatDateTime(now));
        meta.put("notifyTime", "");
        redisCache.hPutAll(detailKey, meta);
        redisCache.expire(detailKey, 30L, TimeUnit.DAYS);

        redisCache.sAdd(userSubsKey, String.valueOf(voucherId));
        redisCache.expire(userSubsKey, 30L, TimeUnit.DAYS);

        return getSubscribeStatus(userId, voucherId);
    }

    /**
     * Cancels an active restock reminder subscription.
     */
    public VoucherSubscribeStatusVo unsubscribe(Long userId, Long voucherId) {
        RedisKeyBuild queueKey = RedisKeyBuild.createRedisKey(RedisKeyManage.VOUCHER_SUBSCRIBE_USERS, voucherId);
        RedisKeyBuild detailKey = RedisKeyBuild.createRedisKey(RedisKeyManage.VOUCHER_SUBSCRIBE_DETAIL, voucherId, userId);
        RedisKeyBuild userSubsKey = RedisKeyBuild.createRedisKey(RedisKeyManage.VOUCHER_USER_SUBSCRIPTIONS, userId);

        redisCache.zRemove(queueKey, String.valueOf(userId));
        redisCache.hPut(detailKey, "status", String.valueOf(SubscribeStatus.CANCELLED.getCode()));
        redisCache.sRemove(userSubsKey, String.valueOf(voucherId));

        return getSubscribeStatus(userId, voucherId);
    }

    /**
     * Batch-subscribes a user to multiple sold-out vouchers.
     */
    public List<VoucherSubscribeStatusVo> batchSubscribe(Long userId, VoucherBatchSubscribeDto dto) {
        List<VoucherSubscribeStatusVo> results = new ArrayList<>();
        for (Long voucherId : dto.getVoucherIds()) {
            try {
                VoucherSubscribeDto single = VoucherSubscribeDto.builder()
                        .voucherId(voucherId)
                        .shopId(dto.getShopId())
                        .channel(dto.getChannel())
                        .build();
                results.add(subscribe(userId, single));
            } catch (BaseException ex) {
                log.debug("Batch subscribe skipped voucherId={} for userId={}: {}", voucherId, userId, ex.getMessage());
                results.add(getSubscribeStatus(userId, voucherId));
            }
        }
        return results;
    }

    public VoucherSubscribeStatusVo getSubscribeStatus(Long userId, Long voucherId) {
        RedisKeyBuild queueKey = RedisKeyBuild.createRedisKey(RedisKeyManage.VOUCHER_SUBSCRIBE_USERS, voucherId);
        long subscriberCount = redisCache.zCard(queueKey);

        if (userId == null) {
            return VoucherSubscribeStatusVo.builder()
                    .voucherId(voucherId)
                    .subscribed(Boolean.FALSE)
                    .status(SubscribeStatus.CANCELLED.getCode())
                    .statusDesc("未订阅")
                    .subscriberCount(subscriberCount)
                    .build();
        }

        RedisKeyBuild detailKey = RedisKeyBuild.createRedisKey(RedisKeyManage.VOUCHER_SUBSCRIBE_DETAIL, voucherId, userId);
        Map<Object, Object> entries = redisCache.hEntries(detailKey);
        Double inQueue = redisCache.zScore(queueKey, String.valueOf(userId));

        Integer statusCode = entries != null && entries.get("status") != null
                ? Integer.valueOf(String.valueOf(entries.get("status")))
                : (inQueue != null ? SubscribeStatus.SUBSCRIBED.getCode() : SubscribeStatus.CANCELLED.getCode());
        SubscribeStatus statusEnum = SubscribeStatus.fromCode(statusCode);
        boolean active = SubscribeStatus.SUBSCRIBED.getCode().equals(statusCode) && inQueue != null;

        String subTimeStr = entries == null ? null : (String) entries.get("subscribeTime");
        String notifyTimeStr = entries == null ? null : (String) entries.get("notifyTime");
        String channel = entries == null ? "SITE_INBOX" : String.valueOf(entries.getOrDefault("channel", "SITE_INBOX"));

        return VoucherSubscribeStatusVo.builder()
                .voucherId(voucherId)
                .userId(userId)
                .subscribed(active)
                .status(statusCode)
                .statusDesc(statusEnum == null ? "未订阅" : statusEnum.getDesc())
                .subscriberCount(subscriberCount)
                .channel(channel)
                .subscribeTime(DateUtils.parseDateTime(subTimeStr))
                .notifyTime(DateUtils.parseDateTime(notifyTimeStr))
                .build();
    }

    public List<VoucherSubscribeStatusVo> listUserSubscriptions(Long userId) {
        RedisKeyBuild userSubsKey = RedisKeyBuild.createRedisKey(RedisKeyManage.VOUCHER_USER_SUBSCRIPTIONS, userId);
        Set<String> voucherIds = redisCache.sMembers(userSubsKey);
        if (voucherIds == null || voucherIds.isEmpty()) {
            return Collections.emptyList();
        }
        return voucherIds.stream()
                .map(Long::valueOf)
                .map(vid -> getSubscribeStatus(userId, vid))
                .toList();
    }

    /**
     * Wakes up subscribed users in FIFO order when merchant restocks or order cancellation releases stock.
     */
    public int notifySubscribersOnStockAvailable(Long voucherId, int availableDelta, String triggerSource) {
        if (voucherId == null || availableDelta <= 0) {
            return 0;
        }
        RedisKeyBuild queueKey = RedisKeyBuild.createRedisKey(RedisKeyManage.VOUCHER_SUBSCRIBE_USERS, voucherId);
        int notifyQuota = Math.max(availableDelta * 3, 10);
        Set<String> subscribers = redisCache.zRange(queueKey, 0, notifyQuota - 1L);
        if (subscribers == null || subscribers.isEmpty()) {
            return 0;
        }

        Voucher voucher = voucherMapper.selectById(voucherId);
        String title = voucher == null ? ("优惠券#" + voucherId) : voucher.getTitle();
        String nowStr = DateUtils.formatDateTime(DateUtils.now());
        int notified = 0;

        for (String uidStr : subscribers) {
            Long removed = redisCache.zRemove(queueKey, uidStr);
            if (removed == null || removed <= 0L) {
                continue;
            }
            Long uid = Long.valueOf(uidStr);
            RedisKeyBuild detailKey = RedisKeyBuild.createRedisKey(RedisKeyManage.VOUCHER_SUBSCRIBE_DETAIL, voucherId, uid);
            redisCache.hPut(detailKey, "status", String.valueOf(SubscribeStatus.NOTIFIED.getCode()));
            redisCache.hPut(detailKey, "notifyTime", nowStr);

            String record = String.format("【SpotWave到券提醒】您订阅的「%s」已释放%d张库存（来源:%s），请尽快前往抢购！[userId=%d]",
                    title, availableDelta, triggerSource, uid);
            restockNotificationFeed.addLast(record);
            if (restockFeedSize.incrementAndGet() > MAX_NOTIFICATION_FEED_SIZE) {
                if (restockNotificationFeed.pollFirst() != null) {
                    restockFeedSize.decrementAndGet();
                }
            }
            notified++;
        }
        log.info("Woke up {} restock subscribers for voucherId={} (delta={}, source={})",
                notified, voucherId, availableDelta, triggerSource);
        return notified;
    }

    /**
     * Schedules a pre-sale 2-minute delayed reminder in the partitioned Redisson delay queue.
     */
    public SeckillReminderMessageDto schedulePreSaleReminder(Voucher voucher,
                                                             SeckillVoucher seckillVoucher,
                                                             List<Long> extraTargetUserIds) {
        if (voucher == null || seckillVoucher == null || seckillVoucher.getBeginTime() == null) {
            return null;
        }
        Shop shop = shopMapper.selectById(voucher.getShopId());
        LocalDateTime now = DateUtils.now();
        LocalDateTime targetFireTime = seckillVoucher.getBeginTime()
                .minusSeconds(WaveConstants.PRE_SALE_REMINDER_LEAD_SECONDS);
        long delaySeconds = Math.max(0L, Duration.between(now, targetFireTime).getSeconds());

        SeckillReminderMessageDto payload = SeckillReminderMessageDto.builder()
                .reminderBatchId(UUID.randomUUID().toString())
                .voucherId(voucher.getId())
                .shopId(voucher.getShopId())
                .shopName(shop == null ? "SpotWave精选商户" : shop.getName())
                .voucherTitle(voucher.getTitle())
                .beginTime(seckillVoucher.getBeginTime())
                .scheduleTime(targetFireTime)
                .minLevel(seckillVoucher.getMinLevel())
                .allowedLevels(seckillVoucher.getAllowedLevels())
                .targetUserIds(extraTargetUserIds == null ? Collections.emptyList() : extraTargetUserIds)
                .topBuyerLimit(20)
                .build();

        DelayQueueContext delayQueueContext = delayQueueContextProvider.getIfAvailable();
        if (delayQueueContext != null) {
            delayQueueContext.sendMessage(
                    SeckillReminderConsumerTask.TOPIC,
                    String.valueOf(voucher.getId()),
                    JSON.toJSONString(payload),
                    delaySeconds,
                    TimeUnit.SECONDS
            );
            log.info("Scheduled pre-sale 2-min delay reminder for voucherId={}, delaySeconds={}",
                    voucher.getId(), delaySeconds);
        }
        return payload;
    }

    public List<String> getRestockNotificationFeed() {
        return Collections.unmodifiableList(new ArrayList<>(restockNotificationFeed));
    }

    private Integer resolveLiveStock(Long voucherId, SeckillVoucher dbVoucher) {
        String cached = redisCache.get(RedisKeyBuild.createRedisKey(RedisKeyManage.SECKILL_STOCK, voucherId));
        if (cached != null && !cached.isBlank()) {
            try {
                return Integer.parseInt(cached);
            } catch (NumberFormatException ignored) {
                return dbVoucher.getStock();
            }
        }
        return dbVoucher.getStock() == null ? 0 : dbVoucher.getStock();
    }
}
