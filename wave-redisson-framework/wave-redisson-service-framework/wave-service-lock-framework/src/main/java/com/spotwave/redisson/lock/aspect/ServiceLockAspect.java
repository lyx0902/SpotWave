package com.spotwave.redisson.lock.aspect;

import com.spotwave.common.util.SpringUtil;
import com.spotwave.redisson.common.enums.LockInfoType;
import com.spotwave.redisson.common.handle.LockInfoHandle;
import com.spotwave.redisson.common.handle.LockInfoHandleFactory;
import com.spotwave.redisson.lock.annotation.ServiceLock;
import com.spotwave.redisson.lock.core.ServiceLockTool;
import com.spotwave.redisson.lock.strategy.LockTimeOutHandler;
import lombok.RequiredArgsConstructor;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;

/**
 * AOP aspect executing {@link ServiceLock}-annotated methods inside a distributed Redisson lock.
 * Ordered with highest precedence so distributed locks always wrap Spring {@code @Transactional} boundaries.
 */
@Aspect
@Order(Ordered.HIGHEST_PRECEDENCE)
@RequiredArgsConstructor
public class ServiceLockAspect {

    private final LockInfoHandleFactory lockInfoHandleFactory;
    private final ServiceLockTool serviceLockTool;

    @Around("@annotation(serviceLock)")
    public Object around(ProceedingJoinPoint joinPoint, ServiceLock serviceLock) {
        LockInfoHandle handle = lockInfoHandleFactory.getLockInfoHandle(LockInfoType.SERVICE_LOCK);
        String lockName = handle.getLockName(joinPoint, serviceLock.name(), serviceLock.keys());
        LockTimeOutHandler timeoutHandler = resolveTimeoutHandler(serviceLock);

        return serviceLockTool.executeByFullKey(
                serviceLock.lockType(),
                lockName,
                serviceLock.waitTime(),
                serviceLock.leaseTime(),
                serviceLock.timeUnit(),
                timeoutHandler,
                serviceLock.useLocalPreLock(),
                () -> proceedUnchecked(joinPoint)
        );
    }

    private LockTimeOutHandler resolveTimeoutHandler(ServiceLock serviceLock) {
        String customBean = serviceLock.customLockTimeoutStrategy();
        if (customBean != null && !customBean.isBlank() && SpringUtil.isInitialized()) {
            return SpringUtil.getBean(customBean, LockTimeOutHandler.class);
        }
        return serviceLock.lockTimeoutStrategy();
    }

    private Object proceedUnchecked(ProceedingJoinPoint joinPoint) {
        try {
            return joinPoint.proceed();
        } catch (RuntimeException ex) {
            throw ex;
        } catch (Throwable throwable) {
            throw new IllegalStateException(throwable);
        }
    }
}
