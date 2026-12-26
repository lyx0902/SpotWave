package com.spotwave.redisson.delay.core;

import org.redisson.api.RBlockingQueue;
import org.redisson.api.RDelayedQueue;
import org.redisson.api.RedissonClient;

import java.util.concurrent.TimeUnit;

/**
 * Wraps a single Redisson {@link RBlockingQueue} and paired {@link RDelayedQueue} partition.
 */
public class DelayPartitionQueue {

    private final String queueName;
    private final RBlockingQueue<String> blockingQueue;
    private final RDelayedQueue<String> delayedQueue;

    public DelayPartitionQueue(RedissonClient redissonClient, String queueName) {
        this.queueName = queueName;
        this.blockingQueue = redissonClient.getBlockingQueue(queueName);
        this.delayedQueue = redissonClient.getDelayedQueue(blockingQueue);
    }

    public void offer(String content, long delayTime, TimeUnit timeUnit) {
        delayedQueue.offer(content, Math.max(0L, delayTime), timeUnit);
    }

    public String poll(long timeout, TimeUnit unit) throws InterruptedException {
        return blockingQueue.poll(timeout, unit);
    }

    public void destroy() {
        delayedQueue.destroy();
    }

    public String getQueueName() {
        return queueName;
    }
}
