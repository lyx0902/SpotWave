package com.spotwave.core.service;

import com.spotwave.common.constant.WaveConstants;
import com.spotwave.common.util.DateUtils;
import com.spotwave.core.entity.User;
import com.spotwave.parameter.vo.ShopTopBuyerVo;
import com.spotwave.redis.core.RedisCache;
import com.spotwave.redis.core.RedisKeyBuild;
import com.spotwave.redis.core.RedisKeyManage;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Operational leaderboard tracking each shop's daily Top buyers in Redis ZSet with 7-30 day auto TTL archival.
 */
@Service
@RequiredArgsConstructor
public class ShopTopBuyerService {

    private final RedisCache redisCache;
    private final UserService userService;
    private final UserInfoService userInfoService;

    @Value("${spotwave.ops.top-buyer-ttl-days:14}")
    private int retentionDays;

    public void recordPurchase(Long shopId, Long userId) {
        if (shopId == null || userId == null) {
            return;
        }
        String today = DateUtils.formatTodayCompact();
        RedisKeyBuild key = RedisKeyBuild.createRedisKey(RedisKeyManage.SHOP_TOP_BUYER_DAILY, shopId, today);
        redisCache.zIncrementScore(key, String.valueOf(userId), 1.0);
        int boundedDays = Math.max(7, Math.min(30, retentionDays <= 0 ? WaveConstants.TOP_BUYER_RETENTION_DAYS : retentionDays));
        redisCache.expire(key, boundedDays, TimeUnit.DAYS);
    }

    public List<ShopTopBuyerVo> queryDailyTopBuyers(Long shopId, String dateCompact, int topN) {
        if (shopId == null) {
            return Collections.emptyList();
        }
        String statDate = (dateCompact == null || dateCompact.isBlank()) ? DateUtils.formatTodayCompact() : dateCompact;
        int limit = Math.max(1, Math.min(topN, 50));
        RedisKeyBuild key = RedisKeyBuild.createRedisKey(RedisKeyManage.SHOP_TOP_BUYER_DAILY, shopId, statDate);
        Set<ZSetOperations.TypedTuple<String>> tuples = redisCache.zReverseRangeWithScores(key, 0, limit - 1L);
        if (tuples == null || tuples.isEmpty()) {
            return Collections.emptyList();
        }

        List<Long> userIds = new ArrayList<>();
        for (ZSetOperations.TypedTuple<String> tuple : tuples) {
            if (tuple.getValue() != null) {
                userIds.add(Long.valueOf(tuple.getValue()));
            }
        }
        Map<Long, User> userMap = new HashMap<>();
        if (!userIds.isEmpty()) {
            userService.listByIds(userIds).forEach(u -> userMap.put(u.getId(), u));
        }

        List<ShopTopBuyerVo> result = new ArrayList<>(tuples.size());
        int rank = 1;
        for (ZSetOperations.TypedTuple<String> tuple : tuples) {
            if (tuple.getValue() == null) {
                continue;
            }
            Long uid = Long.valueOf(tuple.getValue());
            User user = userMap.get(uid);
            result.add(ShopTopBuyerVo.builder()
                    .shopId(shopId)
                    .userId(uid)
                    .nickName(user == null ? "Wave用户" + uid : user.getNickName())
                    .icon(user == null ? "" : user.getIcon())
                    .level(userInfoService.getMemberLevel(uid))
                    .orderCount(tuple.getScore() == null ? 0L : tuple.getScore().longValue())
                    .rank(rank++)
                    .statDate(statDate)
                    .build());
        }
        return result;
    }

    public List<Long> queryTopBuyerUserIds(Long shopId, String dateCompact, int limit) {
        if (shopId == null) {
            return Collections.emptyList();
        }
        String statDate = (dateCompact == null || dateCompact.isBlank()) ? DateUtils.formatTodayCompact() : dateCompact;
        RedisKeyBuild key = RedisKeyBuild.createRedisKey(RedisKeyManage.SHOP_TOP_BUYER_DAILY, shopId, statDate);
        Set<ZSetOperations.TypedTuple<String>> tuples =
                redisCache.zReverseRangeWithScores(key, 0, Math.max(1, limit) - 1L);
        if (tuples == null || tuples.isEmpty()) {
            return Collections.emptyList();
        }
        return tuples.stream()
                .filter(t -> t.getValue() != null)
                .map(t -> Long.valueOf(t.getValue()))
                .toList();
    }
}
