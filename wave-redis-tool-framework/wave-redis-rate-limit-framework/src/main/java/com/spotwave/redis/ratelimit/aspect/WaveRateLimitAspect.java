package com.spotwave.redis.ratelimit.aspect;

import com.spotwave.common.enums.BaseCode;
import com.spotwave.common.exception.BaseException;
import com.spotwave.redis.ratelimit.annotation.WaveRateLimit;
import com.spotwave.redis.ratelimit.core.RateLimitService;
import com.spotwave.redis.ratelimit.enums.RateLimitDimension;
import com.spotwave.redis.ratelimit.model.RateLimitContext;
import com.spotwave.redis.ratelimit.model.RateLimitDecision;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.context.expression.MethodBasedEvaluationContext;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.ParameterNameDiscoverer;
import org.springframework.expression.ExpressionParser;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.lang.reflect.Method;

/**
 * AOP aspect intercepting {@link WaveRateLimit} methods and enforcing Redis Lua rate limits.
 */
@Aspect
@RequiredArgsConstructor
public class WaveRateLimitAspect {

    private final RateLimitService rateLimitService;
    private final ExpressionParser parser = new SpelExpressionParser();
    private final ParameterNameDiscoverer nameDiscoverer = new DefaultParameterNameDiscoverer();

    @Around("@annotation(rateLimit)")
    public Object around(ProceedingJoinPoint joinPoint, WaveRateLimit rateLimit) throws Throwable {
        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        Method method = signature.getMethod();
        HttpServletRequest request = currentRequest();

        String subject = resolveSubject(joinPoint, method, request, rateLimit);
        RateLimitContext context = RateLimitContext.builder()
                .scene(rateLimit.scene())
                .dimension(rateLimit.dimension())
                .subjectKey(subject)
                .algorithm(rateLimit.algorithm())
                .limit(rateLimit.limit())
                .windowSeconds(rateLimit.windowSeconds())
                .burstCapacity(rateLimit.burstCapacity())
                .refillRatePerSecond(rateLimit.refillRatePerSecond())
                .requestedTokens(1)
                .apiPath(request == null ? method.getName() : request.getRequestURI())
                .clientIp(resolveClientIp(request))
                .build();

        RateLimitDecision decision = rateLimitService.evaluate(context);
        if (!decision.isAllowed()) {
            if (decision.isBlacklisted()) {
                throw new BaseException(BaseCode.RATE_LIMIT_BLACKLISTED);
            }
            throw new BaseException(BaseCode.RATE_LIMIT_EXCEEDED, rateLimit.message());
        }
        return joinPoint.proceed();
    }

    private String resolveSubject(ProceedingJoinPoint joinPoint,
                                  Method method,
                                  HttpServletRequest request,
                                  WaveRateLimit rateLimit) {
        if (!rateLimit.subjectExpression().isBlank()) {
            MethodBasedEvaluationContext evalContext =
                    new MethodBasedEvaluationContext(joinPoint.getTarget(), method, joinPoint.getArgs(), nameDiscoverer);
            Object val = parser.parseExpression(rateLimit.subjectExpression()).getValue(evalContext);
            if (val != null) {
                return String.valueOf(val);
            }
        }
        if (rateLimit.dimension() == RateLimitDimension.IP) {
            return resolveClientIp(request);
        }
        if (rateLimit.dimension() == RateLimitDimension.API) {
            return request == null ? method.getDeclaringClass().getSimpleName() + "." + method.getName() : request.getRequestURI();
        }
        return method.getName();
    }

    private HttpServletRequest currentRequest() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            return attrs.getRequest();
        }
        return null;
    }

    public static String resolveClientIp(HttpServletRequest request) {
        if (request == null) {
            return "127.0.0.1";
        }
        String remoteAddr = request.getRemoteAddr();
        if (remoteAddr == null || remoteAddr.isBlank()) {
            return "127.0.0.1";
        }
        // Only trust forwarding headers when the direct TCP peer is a trusted loopback/private reverse proxy.
        if (isTrustedProxy(remoteAddr)) {
            String realIp = request.getHeader("X-Real-IP");
            if (realIp != null && !realIp.isBlank() && isPlausibleIp(realIp.trim())) {
                return realIp.trim();
            }
            String forwarded = request.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                // Walk from right to left to find the first untrusted client hop (blocks client-spoofed leftmost IP).
                String[] hops = forwarded.split(",");
                for (int i = hops.length - 1; i >= 0; i--) {
                    String candidate = hops[i].trim();
                    if (!candidate.isEmpty() && isPlausibleIp(candidate) && !isTrustedProxy(candidate)) {
                        return candidate;
                    }
                }
            }
        }
        return remoteAddr;
    }

    private static boolean isTrustedProxy(String ip) {
        if ("127.0.0.1".equals(ip) || "::1".equals(ip) || "0:0:0:0:0:0:0:1".equals(ip)) {
            return true;
        }
        if (ip.startsWith("10.") || ip.startsWith("192.168.")) {
            return true;
        }
        if (ip.startsWith("172.")) {
            String[] parts = ip.split("\\.");
            if (parts.length == 4) {
                try {
                    int second = Integer.parseInt(parts[1]);
                    return second >= 16 && second <= 31;
                } catch (NumberFormatException ignored) {
                    return false;
                }
            }
        }
        return false;
    }

    private static boolean isPlausibleIp(String candidate) {
        return candidate.length() <= 45 && candidate.matches("^[0-9a-fA-F.:]+$");
    }
}
