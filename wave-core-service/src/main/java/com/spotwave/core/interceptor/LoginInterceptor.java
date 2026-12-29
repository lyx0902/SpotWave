package com.spotwave.core.interceptor;

import com.alibaba.fastjson2.JSON;
import com.spotwave.common.enums.BaseCode;
import com.spotwave.common.result.ApiResult;
import com.spotwave.core.config.SpotWaveAuthProperties;
import com.spotwave.core.context.UserHolder;
import com.spotwave.core.security.RequireRole;
import com.spotwave.parameter.dto.UserDto;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.lang.NonNull;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Second-stage authentication and RBAC interceptor enforcing login state and {@link RequireRole} annotations.
 */
public class LoginInterceptor implements HandlerInterceptor {

    private final SpotWaveAuthProperties authProperties;

    public LoginInterceptor() {
        this(null);
    }

    public LoginInterceptor(SpotWaveAuthProperties authProperties) {
        this.authProperties = authProperties;
    }

    @Override
    public boolean preHandle(@NonNull HttpServletRequest request,
                             @NonNull HttpServletResponse response,
                             @NonNull Object handler) throws Exception {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        UserDto user = UserHolder.getUser();
        if (user == null || user.getId() == null || user.getId() <= 0) {
            writeError(response, HttpServletResponse.SC_UNAUTHORIZED, ApiResult.fail(BaseCode.UNAUTHORIZED));
            return false;
        }
        if (handler instanceof HandlerMethod handlerMethod) {
            RequireRole requireRole = handlerMethod.getMethodAnnotation(RequireRole.class);
            if (requireRole == null) {
                requireRole = handlerMethod.getBeanType().getAnnotation(RequireRole.class);
            }
            if (requireRole != null && requireRole.value().length > 0) {
                String actualRole = resolveEffectiveRole(user);
                boolean matched = Arrays.stream(requireRole.value())
                        .anyMatch(allowed -> allowed.equalsIgnoreCase(actualRole));
                if (!matched) {
                    writeError(response, HttpServletResponse.SC_FORBIDDEN,
                            ApiResult.fail(BaseCode.FORBIDDEN.getCode(), "权限不足，当前角色[" + actualRole + "]无权执行该操作"));
                    return false;
                }
            }
        }
        return true;
    }

    private String resolveEffectiveRole(UserDto user) {
        if (user.getRole() != null && !user.getRole().isBlank()) {
            return user.getRole().trim().toUpperCase();
        }
        if (authProperties != null) {
            return authProperties.resolveRole(user.getId());
        }
        return "USER";
    }

    private void writeError(HttpServletResponse response, int status, ApiResult<?> body) throws Exception {
        response.setStatus(status);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(JSON.toJSONString(body));
    }
}
