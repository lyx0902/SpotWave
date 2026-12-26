package com.spotwave.redisson.common.handle;

import com.spotwave.common.constant.LockConstants;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.context.expression.MethodBasedEvaluationContext;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.ParameterNameDiscoverer;
import org.springframework.expression.EvaluationContext;
import org.springframework.expression.ExpressionParser;
import org.springframework.expression.spel.standard.SpelExpressionParser;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Base SpEL lock key parser translating {@code #param} / {@code #dto.field} expressions into namespaced keys.
 */
public abstract class AbstractLockInfoHandle implements LockInfoHandle {

    private final ExpressionParser parser = new SpelExpressionParser();
    private final ParameterNameDiscoverer nameDiscoverer = new DefaultParameterNameDiscoverer();

    protected abstract String getLockPrefixName();

    @Override
    public String getLockName(JoinPoint joinPoint, String name, String[] keys) {
        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        Method method = signature.getMethod();
        return getLockName(joinPoint.getTarget(), method, joinPoint.getArgs(), name, keys);
    }

    @Override
    public String getLockName(Object target, Method method, Object[] args, String name, String[] keys) {
        List<String> resolvedParts = new ArrayList<>();
        if (keys != null && keys.length > 0) {
            EvaluationContext context = new MethodBasedEvaluationContext(target, method, args, nameDiscoverer);
            for (String keyExpr : keys) {
                if (keyExpr == null || keyExpr.isBlank()) {
                    continue;
                }
                String value = evaluateKey(keyExpr, context);
                if (value != null && !value.isBlank()) {
                    resolvedParts.add(value);
                }
            }
        }
        return buildKey(name, resolvedParts);
    }

    @Override
    public String simpleGetLockName(String name, String[] keys) {
        List<String> parts = new ArrayList<>();
        if (keys != null) {
            for (String key : keys) {
                if (key != null && !key.isBlank()) {
                    parts.add(key);
                }
            }
        }
        return buildKey(name, parts);
    }

    private String evaluateKey(String keyExpr, EvaluationContext context) {
        String trimmed = keyExpr.trim();
        if (trimmed.contains("#") || trimmed.startsWith("'")) {
            Object val = parser.parseExpression(trimmed).getValue(context);
            return val == null ? "null" : String.valueOf(val);
        }
        return trimmed;
    }

    private String buildKey(String name, List<String> parts) {
        StringBuilder sb = new StringBuilder(getLockPrefixName());
        if (name != null && !name.isBlank()) {
            sb.append(name);
        } else {
            sb.append("default");
        }
        for (String part : parts) {
            sb.append(LockConstants.LOCK_DELIMITER).append(part);
        }
        return sb.toString();
    }
}
