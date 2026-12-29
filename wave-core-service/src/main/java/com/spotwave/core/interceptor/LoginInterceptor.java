package com.spotwave.core.interceptor;

import com.alibaba.fastjson2.JSON;
import com.spotwave.common.enums.BaseCode;
import com.spotwave.common.result.ApiResult;
import com.spotwave.core.context.UserHolder;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.lang.NonNull;
import org.springframework.web.servlet.HandlerInterceptor;

import java.nio.charset.StandardCharsets;

/**
 * Second-stage authentication interceptor enforcing login state on protected API routes.
 */
public class LoginInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(@NonNull HttpServletRequest request,
                             @NonNull HttpServletResponse response,
                             @NonNull Object handler) throws Exception {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        if (UserHolder.getUserId() == null || UserHolder.getUserId() <= 0) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.getWriter().write(JSON.toJSONString(ApiResult.fail(BaseCode.UNAUTHORIZED)));
            return false;
        }
        return true;
    }
}
