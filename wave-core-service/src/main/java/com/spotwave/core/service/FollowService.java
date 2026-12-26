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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Set;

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
                if (save(relation)) {
                    redisCache.sAdd(followKey, String.valueOf(followUserId));
                    userInfoService.adjustFollowee(currentUserId, 1);
                    userInfoService.adjustFans(followUserId, 1);
                }
            }
        } else {
            boolean removed = remove(new LambdaQueryWrapper<Follow>()
                    .eq(Follow::getUserId, currentUserId)
                    .eq(Follow::getFollowUserId, followUserId));
            if (removed) {
                redisCache.sRemove(followKey, String.valueOf(followUserId));
                userInfoService.adjustFollowee(currentUserId, -1);
                userInfoService.adjustFans(followUserId, -1);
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
        return lambdaQuery()
                .eq(Follow::getUserId, currentUserId)
                .eq(Follow::getFollowUserId, followUserId)
                .count() > 0;
    }

    public List<UserDto> commonFollows(Long currentUserId, Long targetUserId) {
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

    public List<Long> listFollowerIds(Long followUserId) {
        return lambdaQuery()
                .eq(Follow::getFollowUserId, followUserId)
                .list()
                .stream()
                .map(Follow::getUserId)
                .toList();
    }
}
