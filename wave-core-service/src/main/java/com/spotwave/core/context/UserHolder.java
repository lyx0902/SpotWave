package com.spotwave.core.context;

import com.spotwave.parameter.dto.UserDto;

/**
 * Request-scoped ThreadLocal holder for the currently authenticated SpotWave user.
 */
public final class UserHolder {

    private static final ThreadLocal<UserDto> THREAD_LOCAL = new ThreadLocal<>();

    private UserHolder() {
    }

    public static void saveUser(UserDto user) {
        THREAD_LOCAL.set(user);
    }

    public static UserDto getUser() {
        return THREAD_LOCAL.get();
    }

    public static Long getUserId() {
        UserDto user = THREAD_LOCAL.get();
        return user == null ? null : user.getId();
    }

    public static void removeUser() {
        THREAD_LOCAL.remove();
    }
}
