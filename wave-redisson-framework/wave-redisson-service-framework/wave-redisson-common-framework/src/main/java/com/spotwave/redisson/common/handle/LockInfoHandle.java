package com.spotwave.redisson.common.handle;

import org.aspectj.lang.JoinPoint;

import java.lang.reflect.Method;

/**
 * Resolves full distributed lock names from SpEL key expressions and runtime method arguments.
 */
public interface LockInfoHandle {

    String getLockName(JoinPoint joinPoint, String name, String[] keys);

    String getLockName(Object target, Method method, Object[] args, String name, String[] keys);

    String simpleGetLockName(String name, String[] keys);
}
