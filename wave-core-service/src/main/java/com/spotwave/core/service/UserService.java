package com.spotwave.core.service;

import cn.hutool.core.util.RandomUtil;
import cn.hutool.crypto.digest.DigestUtil;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.spotwave.common.constant.WaveConstants;
import com.spotwave.common.enums.BaseCode;
import com.spotwave.common.exception.BaseException;
import com.spotwave.common.util.DateUtils;
import com.spotwave.core.context.UserHolder;
import com.spotwave.core.entity.Sign;
import com.spotwave.core.entity.User;
import com.spotwave.core.entity.UserInfo;
import com.spotwave.core.mapper.SignMapper;
import com.spotwave.core.mapper.UserMapper;
import com.spotwave.idgen.core.SnowflakeIdGenerator;
import com.spotwave.parameter.dto.LoginFormDto;
import com.spotwave.parameter.dto.RegisterFormDto;
import com.spotwave.parameter.dto.UserDto;
import com.spotwave.parameter.dto.UserInfoUpdateDto;
import com.spotwave.parameter.vo.LoginVo;
import com.spotwave.parameter.vo.UserProfileVo;
import com.spotwave.redis.core.RedisCache;
import com.spotwave.redis.core.RedisKeyBuild;
import com.spotwave.redis.core.RedisKeyManage;
import com.spotwave.redisson.bloom.core.BloomFilterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.connection.BitFieldSubCommands;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * User authentication, registration, BitMap continuous sign-in, and HyperLogLog UV analytics service.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserService extends ServiceImpl<UserMapper, User> {

    private static final Pattern PHONE_PATTERN = Pattern.compile("^1[3-9]\\d{9}$");

    private final RedisCache redisCache;
    private final UserPhoneService userPhoneService;
    private final UserInfoService userInfoService;
    private final SignMapper signMapper;
    private final SnowflakeIdGenerator snowflakeIdGenerator;
    private final ObjectProvider<BloomFilterRegistry> bloomFilterRegistryProvider;

    public String sendCode(String phone) {
        validatePhone(phone);
        String code = RandomUtil.randomNumbers(6);
        RedisKeyBuild codeKey = RedisKeyBuild.createRedisKey(RedisKeyManage.LOGIN_CODE, phone);
        redisCache.set(codeKey, code, WaveConstants.LOGIN_CODE_TTL_MINUTES, TimeUnit.MINUTES);
        log.info("SpotWave SMS verification code issued for phone={}: {}", maskPhone(phone), code);
        return code;
    }

    @Transactional(rollbackFor = Exception.class)
    public LoginVo login(LoginFormDto form) {
        validatePhone(form.getPhone());
        String phone = form.getPhone().trim();
        Long userId = userPhoneService.findUserIdByPhone(phone);
        User user;

        if (form.getCode() != null && !form.getCode().isBlank()) {
            RedisKeyBuild codeKey = RedisKeyBuild.createRedisKey(RedisKeyManage.LOGIN_CODE, phone);
            String cachedCode = redisCache.get(codeKey);
            if (cachedCode == null || !cachedCode.equals(form.getCode().trim())) {
                throw new BaseException(BaseCode.VERIFY_CODE_INVALID);
            }
            redisCache.delete(codeKey);
            user = userId == null ? createNewUser(phone, null, null) : getById(userId);
            if (user == null) {
                user = createNewUser(phone, null, null);
            }
        } else if (form.getPassword() != null && !form.getPassword().isBlank()) {
            if (userId == null) {
                throw new BaseException(BaseCode.PASSWORD_INVALID);
            }
            user = getById(userId);
            String hashed = DigestUtil.md5Hex(form.getPassword());
            if (user == null || (!hashed.equals(user.getPassword()) && !form.getPassword().equals(user.getPassword()))) {
                throw new BaseException(BaseCode.PASSWORD_INVALID);
            }
        } else {
            throw new BaseException(BaseCode.PARAMETER_ERROR, "请提供短信验证码或登录密码");
        }

        return issueSessionToken(user);
    }

    @Transactional(rollbackFor = Exception.class)
    public LoginVo register(RegisterFormDto form) {
        validatePhone(form.getPhone());
        String phone = form.getPhone().trim();
        RedisKeyBuild codeKey = RedisKeyBuild.createRedisKey(RedisKeyManage.LOGIN_CODE, phone);
        String cachedCode = redisCache.get(codeKey);
        if (cachedCode == null || !cachedCode.equals(form.getCode().trim())) {
            throw new BaseException(BaseCode.VERIFY_CODE_INVALID);
        }
        if (userPhoneService.existsByPhone(phone)) {
            throw new BaseException(BaseCode.PHONE_ALREADY_REGISTERED);
        }
        redisCache.delete(codeKey);
        User created = createNewUser(phone, form.getPassword(), form.getNickName());
        return issueSessionToken(created);
    }

    public void logout(String token) {
        if (token != null && !token.isBlank()) {
            String normalized = token.startsWith("Bearer ") ? token.substring(7).trim() : token.trim();
            redisCache.delete(RedisKeyBuild.createRedisKey(RedisKeyManage.LOGIN_USER_TOKEN, normalized));
        }
        UserHolder.removeUser();
    }

    public UserProfileVo getUserProfile(Long userId) {
        User user = getById(userId);
        if (user == null) {
            throw new BaseException(BaseCode.USER_NOT_EXIST);
        }
        UserInfo info = userInfoService.getOrCreateInfo(userId);
        int continuousDays = queryContinuousSignDays(userId);
        return UserProfileVo.builder()
                .id(user.getId())
                .phone(maskPhone(user.getPhone()))
                .nickName(user.getNickName())
                .icon(user.getIcon())
                .city(info.getCity())
                .introduce(info.getIntroduce())
                .fans(info.getFans())
                .followee(info.getFollowee())
                .gender(info.getGender())
                .birthday(info.getBirthday())
                .credits(info.getCredits())
                .level(info.getLevel())
                .continuousSignDays(continuousDays)
                .build();
    }

    @Transactional(rollbackFor = Exception.class)
    public UserProfileVo updateCurrentUserProfile(Long userId, UserInfoUpdateDto dto, String token) {
        User user = getById(userId);
        if (user == null) {
            throw new BaseException(BaseCode.USER_NOT_EXIST);
        }
        boolean userChanged = false;
        if (dto.getNickName() != null && !dto.getNickName().isBlank()) {
            user.setNickName(dto.getNickName().trim());
            userChanged = true;
        }
        if (dto.getIcon() != null && !dto.getIcon().isBlank()) {
            user.setIcon(dto.getIcon().trim());
            userChanged = true;
        }
        if (userChanged) {
            user.setUpdateTime(LocalDateTime.now());
            updateById(user);
        }
        UserInfo updatedInfo = userInfoService.updateProfile(userId, dto);
        if (token != null && !token.isBlank()) {
            String normalized = token.startsWith("Bearer ") ? token.substring(7).trim() : token.trim();
            UserDto refreshed = UserDto.builder()
                    .id(user.getId())
                    .nickName(user.getNickName())
                    .icon(user.getIcon())
                    .level(updatedInfo.getLevel())
                    .build();
            redisCache.setJson(
                    RedisKeyBuild.createRedisKey(RedisKeyManage.LOGIN_USER_TOKEN, normalized),
                    refreshed,
                    WaveConstants.LOGIN_USER_TTL_MINUTES,
                    TimeUnit.MINUTES
            );
        }
        return getUserProfile(userId);
    }

    /**
     * Performs daily check-in using Redis BitMap and persists an audit row into tb_sign.
     */
    public int sign(Long userId) {
        LocalDateTime now = DateUtils.now();
        String yearMonth = DateUtils.formatYearMonth(now);
        int dayOfMonth = now.getDayOfMonth();
        RedisKeyBuild signKey = RedisKeyBuild.createRedisKey(RedisKeyManage.USER_SIGN, userId, yearMonth);
        Boolean alreadySigned = redisCache.setBit(signKey, dayOfMonth - 1L, true);
        redisCache.expire(signKey, 90L, TimeUnit.DAYS);

        if (!Boolean.TRUE.equals(alreadySigned)) {
            LocalDate today = now.toLocalDate();
            Sign record = Sign.builder()
                    .userId(userId)
                    .year(today.getYear())
                    .month(today.getMonthValue())
                    .date(today)
                    .isBackup(0)
                    .build();
            try {
                signMapper.insert(record);
            } catch (Exception ex) {
                log.debug("Daily sign record already persisted for userId={}, date={}", userId, today);
            }
        }
        return queryContinuousSignDays(userId);
    }

    /**
     * Counts consecutive signed days up to today within the current month via Redis BITFIELD.
     */
    public int queryContinuousSignDays(Long userId) {
        LocalDateTime now = DateUtils.now();
        String yearMonth = DateUtils.formatYearMonth(now);
        int dayOfMonth = now.getDayOfMonth();
        RedisKeyBuild signKey = RedisKeyBuild.createRedisKey(RedisKeyManage.USER_SIGN, userId, yearMonth);

        List<Long> bitResult = redisCache.bitField(
                signKey,
                BitFieldSubCommands.create()
                        .get(BitFieldSubCommands.BitFieldType.unsigned(dayOfMonth))
                        .valueAt(0)
        );
        if (bitResult == null || bitResult.isEmpty() || bitResult.get(0) == null) {
            return 0;
        }
        return countTrailingOnes(bitResult.get(0));
    }

    public int countTrailingOnes(long bitmask) {
        int count = 0;
        long value = bitmask;
        while ((value & 1L) == 1L) {
            count++;
            value >>>= 1;
        }
        return count;
    }

    /**
     * Records a unique daily visitor in Redis HyperLogLog.
     */
    public long recordDailyUv(String visitorKey, String dateCompact) {
        String date = (dateCompact == null || dateCompact.isBlank()) ? DateUtils.formatTodayCompact() : dateCompact;
        RedisKeyBuild uvKey = RedisKeyBuild.createRedisKey(RedisKeyManage.UV_DAILY, date);
        redisCache.pfAdd(uvKey, visitorKey);
        redisCache.expire(uvKey, 30L, TimeUnit.DAYS);
        return redisCache.pfCount(uvKey);
    }

    public long getDailyUv(String dateCompact) {
        String date = (dateCompact == null || dateCompact.isBlank()) ? DateUtils.formatTodayCompact() : dateCompact;
        RedisKeyBuild uvKey = RedisKeyBuild.createRedisKey(RedisKeyManage.UV_DAILY, date);
        return redisCache.pfCount(uvKey);
    }

    private User createNewUser(String phone, String rawPassword, String nickName) {
        long userId = snowflakeIdGenerator.nextId();
        String resolvedNick = (nickName == null || nickName.isBlank())
                ? WaveConstants.USER_NICK_NAME_PREFIX + RandomUtil.randomString(6)
                : nickName.trim();
        String encodedPwd = (rawPassword == null || rawPassword.isBlank()) ? "" : DigestUtil.md5Hex(rawPassword);

        User user = User.builder()
                .id(userId)
                .phone(phone)
                .password(encodedPwd)
                .nickName(resolvedNick)
                .icon("https://api.dicebear.com/9.x/thumbs/svg?seed=wave" + userId)
                .createTime(LocalDateTime.now())
                .updateTime(LocalDateTime.now())
                .build();
        save(user);
        userPhoneService.registerPhoneIndex(phone, userId);
        userInfoService.getOrCreateInfo(userId);

        BloomFilterRegistry registry = bloomFilterRegistryProvider.getIfAvailable();
        if (registry != null) {
            registry.getOrCreate("user").add(String.valueOf(userId));
        }
        return user;
    }

    private LoginVo issueSessionToken(User user) {
        int level = userInfoService.getMemberLevel(user.getId());
        UserDto userDto = UserDto.builder()
                .id(user.getId())
                .nickName(user.getNickName())
                .icon(user.getIcon())
                .level(level)
                .build();
        String token = UUID.randomUUID().toString().replace("-", "");
        RedisKeyBuild tokenKey = RedisKeyBuild.createRedisKey(RedisKeyManage.LOGIN_USER_TOKEN, token);
        redisCache.setJson(tokenKey, userDto, WaveConstants.LOGIN_USER_TTL_MINUTES, TimeUnit.MINUTES);
        recordDailyUv(String.valueOf(user.getId()), null);
        return LoginVo.builder().token(token).user(userDto).build();
    }

    private void validatePhone(String phone) {
        if (phone == null || !PHONE_PATTERN.matcher(phone.trim()).matches()) {
            throw new BaseException(BaseCode.PHONE_FORMAT_INVALID);
        }
    }

    private String maskPhone(String phone) {
        if (phone == null || phone.length() < 7) {
            return phone == null ? "" : phone;
        }
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }
}
