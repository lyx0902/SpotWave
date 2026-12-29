package com.spotwave.core.service;

import com.spotwave.core.context.UserHolder;
import com.spotwave.core.interceptor.LoginInterceptor;
import com.spotwave.core.interceptor.RefreshTokenInterceptor;
import com.spotwave.parameter.dto.UserDto;
import com.spotwave.redis.core.RedisCache;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SessionInterceptorTest {
    private final RedisCache redis = mock(RedisCache.class);
    private final RefreshTokenInterceptor refresh = new RefreshTokenInterceptor(redis);
    private final LoginInterceptor login = new LoginInterceptor();
    private final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/voucher-order/my");

    @AfterEach
    void clear() {
        UserHolder.removeUser();
    }

    @Test
    void missingExpiredIncompleteAndLostDuringRenewalFailClosed() throws Exception {
        UserHolder.saveUser(UserDto.builder().id(7L).build());
        assertUnauthorized();
        verifyNoInteractions(redis);
        request.addHeader("Authorization", "expired");
        when(redis.getJson(any(), eq(UserDto.class))).thenReturn(null, new UserDto(), UserDto.builder().id(2L).build());
        assertUnauthorized();
        assertUnauthorized();
        assertUnauthorized();
        verify(redis).expire(any(), anyLong(), any());
    }

    private void assertUnauthorized() throws Exception {
        var response = new MockHttpServletResponse();
        refresh.preHandle(request, response, this);
        assertFalse(login.preHandle(request, response, this));
        assertEquals(401, response.getStatus());
        assertNull(UserHolder.getUser());
    }

    @Test
    void bearerRenewsAndClearsOnCompletion() throws Exception {
        var response = new MockHttpServletResponse();
        request.addHeader("Authorization", "Bearer valid");
        when(redis.getJson(argThat(key -> key.getRelKey().equals("spotwave:login:token:valid")), eq(UserDto.class)))
                .thenReturn(UserDto.builder().id(8L).build());
        when(redis.expire(any(), anyLong(), any())).thenReturn(true);
        refresh.preHandle(request, response, this);
        assertTrue(login.preHandle(request, response, this));
        assertEquals(8L, UserHolder.getUserId());
        refresh.afterCompletion(request, response, this, new Exception());
        assertNull(UserHolder.getUser());
    }
}
