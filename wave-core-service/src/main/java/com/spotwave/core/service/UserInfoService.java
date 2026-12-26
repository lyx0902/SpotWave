package com.spotwave.core.service;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.spotwave.common.constant.WaveConstants;
import com.spotwave.core.entity.UserInfo;
import com.spotwave.core.mapper.UserInfoMapper;
import com.spotwave.parameter.dto.UserInfoUpdateDto;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * Sharded user profile and member tier (0-9) service.
 */
@Service
public class UserInfoService extends ServiceImpl<UserInfoMapper, UserInfo> {

    public UserInfo getOrCreateInfo(Long userId) {
        UserInfo info = getById(userId);
        if (info != null) {
            return info;
        }
        UserInfo initial = UserInfo.builder()
                .userId(userId)
                .city("")
                .introduce("SpotWave 本地生活探索者")
                .fans(0)
                .followee(0)
                .gender(Boolean.FALSE)
                .credits(0)
                .level(WaveConstants.MIN_MEMBER_LEVEL)
                .createTime(LocalDateTime.now())
                .updateTime(LocalDateTime.now())
                .build();
        save(initial);
        return initial;
    }

    public int getMemberLevel(Long userId) {
        if (userId == null) {
            return WaveConstants.MIN_MEMBER_LEVEL;
        }
        UserInfo info = getById(userId);
        if (info == null || info.getLevel() == null) {
            return WaveConstants.MIN_MEMBER_LEVEL;
        }
        return Math.max(WaveConstants.MIN_MEMBER_LEVEL, Math.min(WaveConstants.MAX_MEMBER_LEVEL, info.getLevel()));
    }

    public UserInfo updateProfile(Long userId, UserInfoUpdateDto dto) {
        UserInfo info = getOrCreateInfo(userId);
        if (dto.getCity() != null) {
            info.setCity(dto.getCity());
        }
        if (dto.getIntroduce() != null) {
            info.setIntroduce(dto.getIntroduce());
        }
        if (dto.getGender() != null) {
            info.setGender(dto.getGender());
        }
        if (dto.getBirthday() != null) {
            info.setBirthday(dto.getBirthday());
        }
        info.setUpdateTime(LocalDateTime.now());
        updateById(info);
        return info;
    }

    public void adjustFans(Long userId, int delta) {
        UserInfo info = getOrCreateInfo(userId);
        int current = info.getFans() == null ? 0 : info.getFans();
        info.setFans(Math.max(0, current + delta));
        info.setUpdateTime(LocalDateTime.now());
        updateById(info);
    }

    public void adjustFollowee(Long userId, int delta) {
        UserInfo info = getOrCreateInfo(userId);
        int current = info.getFollowee() == null ? 0 : info.getFollowee();
        info.setFollowee(Math.max(0, current + delta));
        info.setUpdateTime(LocalDateTime.now());
        updateById(info);
    }
}
