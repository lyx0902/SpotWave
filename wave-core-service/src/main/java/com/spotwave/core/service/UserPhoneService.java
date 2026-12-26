package com.spotwave.core.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.spotwave.core.entity.UserPhone;
import com.spotwave.core.mapper.UserPhoneMapper;
import com.spotwave.idgen.core.SnowflakeIdGenerator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * Phone-to-userId sharded login index service resolving non-sharding-key user lookups.
 */
@Service
@RequiredArgsConstructor
public class UserPhoneService extends ServiceImpl<UserPhoneMapper, UserPhone> {

    private final SnowflakeIdGenerator snowflakeIdGenerator;

    public Long findUserIdByPhone(String phone) {
        if (phone == null || phone.isBlank()) {
            return null;
        }
        UserPhone record = lambdaQuery().eq(UserPhone::getPhone, phone.trim()).one();
        return record == null ? null : record.getUserId();
    }

    public boolean existsByPhone(String phone) {
        return lambdaQuery().eq(UserPhone::getPhone, phone.trim()).count() > 0;
    }

    public UserPhone registerPhoneIndex(String phone, Long userId) {
        UserPhone index = UserPhone.builder()
                .id(snowflakeIdGenerator.nextId())
                .phone(phone.trim())
                .userId(userId)
                .createTime(LocalDateTime.now())
                .build();
        save(index);
        return index;
    }

    public void removeByPhone(String phone) {
        remove(new LambdaQueryWrapper<UserPhone>().eq(UserPhone::getPhone, phone));
    }
}
