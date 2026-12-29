package com.spotwave.core.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.spotwave.common.enums.BaseCode;
import com.spotwave.common.exception.BaseException;
import com.spotwave.core.entity.Follow;
import com.spotwave.core.entity.User;
import com.spotwave.core.mapper.FollowMapper;
import com.spotwave.parameter.dto.UserDto;
import com.spotwave.redis.core.RedisCache;
import com.spotwave.redis.core.RedisKeyBuild;
import com.spotwave.redis.core.RedisKeyManage;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Social follow graph service with Redis Set common-follow intersection.
 */
@Service
@RequiredArgsConstructor
public class FollowService extends ServiceImpl<FollowMapper, Follow> {

    private final RedisCache redisCache;
    private final UserService userService;
    private final UserInfoService userInfoService;

    @Transactional(rollbackFor = Exception.class)
    public void follow(Long currentUserId, Long followUserId, Boolean isFollow) {
        if (currentUserId == null || followUserId == null) {
            throw new BaseException(BaseCode.PARAMETER_ERROR);
        }
        if (currentUserId.equals(followUserId)) {
            throw new BaseException(BaseCode.PARAMETER_ERROR, "不能关注自己");
        }
        RedisKeyBuild followKey = RedisKeyBuild.createRedisKey(RedisKeyManage.FOLLOW_SET, currentUserId);
        if (Boolean.TRUE.equals(isFollow)) {
            if (userService.getById(followUserId) == null) {
                throw new BaseException(BaseCode.USER_NOT_EXIST);
            }
            long exists = lambdaQuery()
                    .eq(Follow::getUserId, currentUserId)
                    .eq(Follow::getFollowUserId, followUserId)
                    .count();
            if (exists == 0) {
                Follow relation = Follow.builder()
                        .userId(currentUserId)
                        .followUserId(followUserId)
                        .createTime(LocalDateTime.now())
                        .build();
                try {
                    if (save(relation)) {
                        userInfoService.adjustFollowee(currentUserId, 1);
                        userInfoService.adjustFans(followUserId, 1);
                        runAfterCommit(() -> {
                            redisCache.sAdd(followKey, String.valueOf(followUserId));
                            redisCache.expire(followKey, 30L, TimeUnit.DAYS);
                        });
                    }
                } catch (DuplicateKeyException ignored) {
                    // Concurrent duplicate follow already persisted
                    runAfterCommit(() -> redisCache.sAdd(followKey, String.valueOf(followUserId)));
                }
            }
        } else {
            boolean removed = remove(new LambdaQueryWrapper<Follow>()
                    .eq(Follow::getUserId, currentUserId)
                    .eq(Follow::getFollowUserId, followUserId));
            if (removed) {
                userInfoService.adjustFollowee(currentUserId, -1);
                userInfoService.adjustFans(followUserId, -1);
                runAfterCommit(() -> redisCache.sRemove(followKey, String.valueOf(followUserId)));
            }
        }
    }

    public boolean isFollow(Long currentUserId, Long followUserId) {
        if (currentUserId == null || followUserId == null) {
            return false;
        }
        RedisKeyBuild followKey = RedisKeyBuild.createRedisKey(RedisKeyManage.FOLLOW_SET, currentUserId);
        Boolean member = redisCache.sIsMember(followKey, String.valueOf(followUserId));
        if (Boolean.TRUE.equals(member)) {
            return true;
        }
        boolean dbExists = lambdaQuery()
                .eq(Follow::getUserId, currentUserId)
                .eq(Follow::getFollowUserId, followUserId)
                .count() > 0;
        if (dbExists) {
            redisCache.sAdd(followKey, String.valueOf(followUserId));
            redisCache.expire(followKey, 30L, TimeUnit.DAYS);
        }
        return dbExists;
    }

    public List<UserDto> commonFollows(Long currentUserId, Long targetUserId) {
        ensureFollowSetLoaded(currentUserId);
        ensureFollowSetLoaded(targetUserId);
        RedisKeyBuild key1 = RedisKeyBuild.createRedisKey(RedisKeyManage.FOLLOW_SET, currentUserId);
        RedisKeyBuild key2 = RedisKeyBuild.createRedisKey(RedisKeyManage.FOLLOW_SET, targetUserId);
        Set<String> intersect = redisCache.sIntersect(key1, key2);
        if (intersect == null || intersect.isEmpty()) {
            return Collections.emptyList();
        }
        List<Long> ids = intersect.stream().map(Long::valueOf).toList();
        List<User> users = userService.listByIds(ids);
        return users.stream()
                .map(u -> UserDto.builder()
                        .id(u.getId())
                        .nickName(u.getNickName())
                        .icon(u.getIcon())
                        .level(userInfoService.getMemberLevel(u.getId()))
                        .build())
                .toList();
    }

    private void ensureFollowSetLoaded(Long userId) {
        if (userId == null) {
            return;
        }
        RedisKeyBuild followKey = RedisKeyBuild.createRedisKey(RedisKeyManage.FOLLOW_SET, userId);
        if (Boolean.TRUE.equals(redisCache.hasKey(followKey))) {
            return;
        }
        List<Follow> rows = lambdaQuery().eq(Follow::getUserId, userId).list();
        if (rows != null && !rows.isEmpty()) {
            String[] members = rows.stream().map(f -> String.valueOf(f.getFollowUserId())).toArray(String[]::new);
            redisCache.sAdd(followKey, members);
            redisCache.expire(followKey, 30L, TimeUnit.DAYS);
        }
    }

    private void runAfterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }

    public List<Long> listFollowerIds(Long followUserId) {
        return lambdaQuery()
                .eq(Follow::getFollowUserId, followUserId)
                .list()
                .stream()
                .map(Follow::getUserId)
                .toList();
    }
}
