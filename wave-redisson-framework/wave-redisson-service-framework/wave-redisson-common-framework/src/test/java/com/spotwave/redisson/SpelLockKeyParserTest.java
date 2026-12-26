package com.spotwave.redisson;

import com.spotwave.redisson.common.cache.LocalLockCache;
import com.spotwave.redisson.common.enums.LockInfoType;
import com.spotwave.redisson.common.handle.LockInfoHandle;
import com.spotwave.redisson.common.handle.LockInfoHandleFactory;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.concurrent.locks.ReentrantLock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

class SpelLockKeyParserTest {

    static class SampleTarget {
        public void placeOrder(Long userId, SamplePayload payload) {
        }
    }

    static class SamplePayload {
        private final Long voucherId;

        SamplePayload(Long voucherId) {
            this.voucherId = voucherId;
        }

        public Long getVoucherId() {
            return voucherId;
        }
    }

    @Test
    void shouldResolveSpelExpressionsAndNestedProperties() throws Exception {
        LockInfoHandleFactory factory = new LockInfoHandleFactory();
        LockInfoHandle serviceHandle = factory.getLockInfoHandle(LockInfoType.SERVICE_LOCK);
        LockInfoHandle repeatHandle = factory.getLockInfoHandle(LockInfoType.REPEAT_EXECUTE_LIMIT);

        SampleTarget target = new SampleTarget();
        Method method = SampleTarget.class.getMethod("placeOrder", Long.class, SamplePayload.class);
        Object[] args = new Object[]{888L, new SamplePayload(2026L)};

        String lockKey = serviceHandle.getLockName(target, method, args, "seckill",
                new String[]{"#userId", "#payload.voucherId", "staticTag"});
        assertEquals("spotwave:lock:seckill:888:2026:staticTag", lockKey);

        String repeatKey = repeatHandle.getLockName(target, method, args, "order_submit",
                new String[]{"#userId", "#payload.voucherId"});
        assertEquals("spotwave:repeat_limit:order_submit:888:2026", repeatKey);
    }

    @Test
    void localLockCacheShouldReturnConsistentLockPerKey() {
        LocalLockCache cache = new LocalLockCache();
        ReentrantLock first = cache.getLock("spotwave:lock:shop:1", true);
        ReentrantLock second = cache.getLock("spotwave:lock:shop:1", true);
        ReentrantLock other = cache.getLock("spotwave:lock:shop:2", true);

        assertSame(first, second);
        assertNotSame(first, other);
    }
}
