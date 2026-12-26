package com.spotwave.redisson.lock;

import com.spotwave.common.exception.SpotWaveFrameException;
import com.spotwave.redisson.common.cache.LocalLockCache;
import com.spotwave.redisson.common.enums.LockType;
import com.spotwave.redisson.common.handle.LockInfoHandleFactory;
import com.spotwave.redisson.common.manager.ServiceLockManager;
import com.spotwave.redisson.lock.core.ServiceLockTool;
import com.spotwave.redisson.lock.strategy.LockTimeOutStrategy;
import org.junit.jupiter.api.Test;
import org.redisson.api.RLock;
import org.redisson.api.RReadWriteLock;
import org.redisson.api.RedissonClient;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ServiceLockToolTest {

    @Test
    void shouldExecuteWithReadLockAndFailFastOnTimeout() throws Exception {
        RedissonClient redissonClient = mock(RedissonClient.class);
        RReadWriteLock rwLock = mock(RReadWriteLock.class);
        RLock readLock = mock(RLock.class);
        RLock fairLock = mock(RLock.class);

        when(redissonClient.getReadWriteLock("spotwave:lock:shop:10")).thenReturn(rwLock);
        when(rwLock.readLock()).thenReturn(readLock);
        when(readLock.tryLock(anyLong(), any(TimeUnit.class))).thenReturn(true);
        when(readLock.isHeldByCurrentThread()).thenReturn(true);

        when(redissonClient.getFairLock("spotwave:lock:order:99")).thenReturn(fairLock);
        when(fairLock.tryLock(anyLong(), any(TimeUnit.class))).thenReturn(false);

        ServiceLockTool tool = new ServiceLockTool(
                new LockInfoHandleFactory(),
                new ServiceLockManager(redissonClient),
                new LocalLockCache()
        );

        String result = tool.execute(LockType.READ, "shop", new String[]{"10"}, () -> "loaded");
        assertEquals("loaded", result);
        verify(readLock).unlock();

        assertThrows(SpotWaveFrameException.class, () ->
                tool.executeByFullKey(LockType.FAIR, "spotwave:lock:order:99", 1L, -1L,
                        TimeUnit.MILLISECONDS, LockTimeOutStrategy.FAIL, false, () -> "never"));
    }
}
