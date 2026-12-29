package com.spotwave.core.config;

import com.spotwave.core.interceptor.LoginInterceptor;
import com.spotwave.core.interceptor.RefreshTokenInterceptor;
import com.spotwave.redis.core.RedisCache;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Paths;

/**
 * Web MVC configuration registering dual token interceptors, CORS policy, and upload resource mapping.
 */
@Configuration
@RequiredArgsConstructor
public class WebMvcConfig implements WebMvcConfigurer {

    private final RedisCache redisCache;

    @Value("${spotwave.upload.base-dir:./uploads}")
    private String uploadBaseDir;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new RefreshTokenInterceptor(redisCache))
                .addPathPatterns("/**")
                .order(0);

        registry.addInterceptor(new LoginInterceptor())
                .excludePathPatterns(
                        "/user/code",
                        "/user/login",
                        "/user/register",
                        "/user/uv",
                        "/user/uv/**",
                        "/user/{id:[0-9]+}",
                        "/user/info/{id:[0-9]+}",
                        "/shop/**",
                        "/shop-type/**",
                        "/blog/hot",
                        "/blog/*",
                        "/blog/likes/*",
                        "/blog/of/user",
                        "/blog-comments/list/**",
                        "/voucher/list/**",
                        "/voucher/detail/**",
                        "/voucher/top-buyers/**",
                        "/voucher-order/pay/callback",
                        "/search/shops",
                        "/search/blogs",
                        "/ai/chat",
                        "/ai/history/**",
                        "/upload/**",
                        "/uploads/**",
                        "/test/**",
                        "/actuator/**",
                        "/doc.html",
                        "/webjars/**",
                        "/v3/api-docs/**",
                        "/swagger-ui/**"
                )
                .order(1);
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/**")
                .allowedOriginPatterns("*")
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
