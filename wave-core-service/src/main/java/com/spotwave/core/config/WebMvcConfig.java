package com.spotwave.core.config;

import com.spotwave.core.interceptor.LoginInterceptor;
import com.spotwave.core.interceptor.RefreshTokenInterceptor;
import com.spotwave.redis.core.RedisCache;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.lang.NonNull;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Paths;
import java.util.List;

/**
 * Web MVC configuration registering dual token interceptors, RBAC, allowlisted CORS, and upload security headers.
 */
@Configuration
@RequiredArgsConstructor
public class WebMvcConfig implements WebMvcConfigurer {

    private final RedisCache redisCache;
    private final SpotWaveAuthProperties authProperties;

    @Value("${spotwave.upload.base-dir:./uploads}")
    private String uploadBaseDir;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new RefreshTokenInterceptor(redisCache))
                .addPathPatterns("/**")
                .order(0);

        registry.addInterceptor(new LoginInterceptor(authProperties))
                .excludePathPatterns(
                        "/user/code",
                        "/user/login",
                        "/user/register",
                        "/user/uv",
                        "/user/uv/**",
                        "/user/{id:[0-9]+}",
                        "/user/info/{id:[0-9]+}",
                        "/shop/{id:[0-9]+}",
                        "/shop/of/type",
                        "/shop/of/name",
                        "/shop-type/**",
                        "/blog/hot",
                        "/blog/{id:[0-9]+}",
                        "/blog/likes/{id:[0-9]+}",
                        "/blog/of/user",
                        "/blog-comments/list/**",
                        "/voucher/list/**",
                        "/voucher/detail/**",
                        "/voucher/top-buyers/**",
                        "/voucher-order/pay/callback",
                        "/search/shops",
                        "/search/blogs",
                        "/ai/chat",
                        "/ai/chat/stream",
                        "/uploads/**",
                        "/test/**",
                        "/actuator/**",
                        "/doc.html",
                        "/webjars/**",
                        "/v3/api-docs/**",
                        "/swagger-ui/**"
                )
                .order(1);

        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(@NonNull HttpServletRequest request,
                                     @NonNull HttpServletResponse response,
                                     @NonNull Object handler) {
                response.setHeader("X-Content-Type-Options", "nosniff");
                return true;
            }
        }).addPathPatterns("/uploads/**").order(2);
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        List<String> origins = authProperties == null || authProperties.getCorsAllowedOrigins() == null
                || authProperties.getCorsAllowedOrigins().isEmpty()
                ? List.of("http://localhost:5173", "http://127.0.0.1:5173")
                : authProperties.getCorsAllowedOrigins();
        registry.addMapping("/**")
                .allowedOrigins(origins.toArray(String[]::new))
                .allowedMethods("GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS")
                .allowedHeaders("*")
                .allowCredentials(true)
                .maxAge(3600L);
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        String location = Paths.get(uploadBaseDir).toAbsolutePath().normalize().toUri().toString();
        if (!location.endsWith("/")) {
            location = location + "/";
        }
        registry.addResourceHandler("/uploads/**")
                .addResourceLocations(location);
    }
}
