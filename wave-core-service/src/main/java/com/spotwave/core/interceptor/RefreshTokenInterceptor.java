package com.spotwave.core.interceptor;

import com.spotwave.common.constant.WaveConstants;
import com.spotwave.core.context.UserHolder;
import com.spotwave.parameter.dto.UserDto;
import com.spotwave.redis.core.RedisCache;
import com.spotwave.redis.core.RedisKeyBuild;
import com.spotwave.redis.core.RedisKeyManage;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.lang.NonNull;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.concurrent.TimeUnit;

/**
 * First-stage interceptor refreshing active user session TTLs on every request and populating {@link UserHolder}.
 */
@RequiredArgsConstructor
public class RefreshTokenInterceptor implements HandlerInterceptor {

    private final RedisCache redisCache;

    @Override
    public boolean preHandle(@NonNull HttpServletRequest request,
                             @NonNull HttpServletResponse response,
                             @NonNull Object handler) {
        UserHolder.removeUser();
        String token = extractToken(request);
        if (token == null || token.isBlank()) {
            return true;
        }
        RedisKeyBuild tokenKey = RedisKeyBuild.createRedisKey(RedisKeyManage.LOGIN_USER_TOKEN, token);
        UserDto user;
        try {
            user = redisCache.getJson(tokenKey, UserDto.class);
        } catch (com.alibaba.fastjson2.JSONException malformedSession) {
            return true;
        }
        if (user == null || user.getId() == null || user.getId() <= 0) {
            return true;
        }
        if (Boolean.TRUE.equals(redisCache.expire(tokenKey, WaveConstants.LOGIN_USER_TTL_MINUTES, TimeUnit.MINUTES))) {
            UserHolder.saveUser(user);
        }
        return true;
    }

    @Override
    public void afterCompletion(@NonNull HttpServletRequest request,
                                @NonNull HttpServletResponse response,
                                @NonNull Object handler,
                                Exception ex) {
        UserHolder.removeUser();
    }

    private String extractToken(HttpServletRequest request) {
        String header = request.getHeader(WaveConstants.AUTHORIZATION_HEADER);
        if (header == null || header.isBlank()) {
            header = request.getHeader("Authorization");
        }
        if (header == null || header.isBlank()) {
            return null;
        }
        String trimmed = header.trim();
        return trimmed.startsWith("Bearer ") ? trimmed.substring(7).trim() : trimmed;
    }
}
