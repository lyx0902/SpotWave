package com.spotwave.idgen;

import com.spotwave.common.exception.SpotWaveFrameException;
import com.spotwave.idgen.config.IdGeneratorProperties;
import com.spotwave.idgen.core.SnowflakeIdGenerator;
import com.spotwave.idgen.handler.WorkAndDataCenterIdHandler;
import com.spotwave.idgen.model.WorkDataCenterId;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SnowflakeIdGeneratorTest {

    @Test
    void shouldGenerateStrictlyUniqueIdsUnderConcurrency() throws Exception {
        SnowflakeIdGenerator generator = new SnowflakeIdGenerator(3L, 7L, 1704067200000L, 5L);
        int threads = 8;
        int perThread = 1000;
        Set<Long> ids = ConcurrentHashMap.newKeySet();
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch latch = new CountDownLatch(threads);

        for (int t = 0; t < threads; t++) {
            pool.submit(() -> {
                try {
                    for (int i = 0; i < perThread; i++) {
                        long id = generator.nextId();
                        ids.add(id);
                        assertEquals(3L, generator.parseDatacenterId(id));
                        assertEquals(7L, generator.parseWorkerId(id));
                    }
                } finally {
                    latch.countDown();
                }
            });
        }
        latch.await();
        pool.shutdown();

        assertEquals(threads * perThread, ids.size());
    }

    @Test
    void shouldRejectLargeClockBackwardDrift() {
        AtomicLong fakeClock = new AtomicLong(1750000000000L);
        SnowflakeIdGenerator generator = new SnowflakeIdGenerator(1L, 1L, 1704067200000L, 5L) {
            @Override
            protected long currentTimeMillis() {
                return fakeClock.get();
            }
        };

        long first = generator.nextId();
        assertTrue(first > 0);
        fakeClock.set(1749999990000L);
        assertThrows(SpotWaveFrameException.class, generator::nextId);
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldAllocateCoordinatesFromRedisLuaScript() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(), any()))
                .thenReturn(List.of(4L, 19L));

        IdGeneratorProperties props = new IdGeneratorProperties();
        WorkAndDataCenterIdHandler handler = new WorkAndDataCenterIdHandler(redisTemplate, props);
        WorkDataCenterId result = handler.allocate();

        assertEquals(4L, result.getDatacenterId());
        assertEquals(19L, result.getWorkerId());
    }
}
