package com.spotwave.redisson.delay.core;

import com.spotwave.common.enums.BaseCode;
import com.spotwave.common.exception.SpotWaveFrameException;
import com.spotwave.redisson.delay.config.DelayQueueProperties;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Central partitioned delay queue producer/consumer coordinator with graceful lifecycle management.
 */
@Slf4j
public class DelayQueueContext implements ApplicationRunner, DisposableBean {

    private final RedissonClient redissonClient;
    private final DelayQueueProperties properties;
    private final IsolationRegionSelector regionSelector;
    private final List<ConsumerTask> consumerTasks;

    private final Map<String, DelayPartitionQueue> queueMap = new ConcurrentHashMap<>();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean destroyed = new AtomicBoolean(false);
    private ExecutorService consumerPool;

    public DelayQueueContext(RedissonClient redissonClient,
                             DelayQueueProperties properties,
                             IsolationRegionSelector regionSelector,
                             List<ConsumerTask> consumerTasks) {
        this.redissonClient = redissonClient;
        this.properties = properties;
        this.regionSelector = regionSelector;
        this.consumerTasks = consumerTasks;
    }

    public void sendMessage(String topic, String content, long delayTime, TimeUnit timeUnit) {
        sendMessage(topic, null, content, delayTime, timeUnit);
    }

    public void sendMessage(String topic, String routingKey, String content, long delayTime, TimeUnit timeUnit) {
        if (destroyed.get()) {
            throw new SpotWaveFrameException(BaseCode.DELAY_QUEUE_ERROR, "DelayQueueContext has already been destroyed");
        }
        try {
            int regionIndex = routingKey == null
                    ? regionSelector.nextRegionIndex()
                    : regionSelector.regionIndexForKey(routingKey);
            String fullQueueName = fullQueueName(topic, regionIndex);
            DelayPartitionQueue partitionQueue = queueMap.computeIfAbsent(
                    fullQueueName,
                    name -> new DelayPartitionQueue(redissonClient, name)
            );
            partitionQueue.offer(content, delayTime, timeUnit);
            log.debug("Enqueued delayed message into [{}] with delay={} {}", fullQueueName, delayTime, timeUnit);
        } catch (Exception ex) {
            throw new SpotWaveFrameException(BaseCode.DELAY_QUEUE_ERROR, ex);
        }
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!properties.isEnabled() || consumerTasks == null || consumerTasks.isEmpty()) {
            return;
        }
        int totalPartitions = consumerTasks.size() * regionSelector.getRegionCount();
        int coreSize = Math.max(properties.getCorePoolSize(), totalPartitions);
        int maxSize = Math.max(properties.getMaxPoolSize(), coreSize);
        AtomicInteger threadIdx = new AtomicInteger(1);
        ThreadFactory factory = r -> {
            Thread t = new Thread(r, "wave-delay-consumer-" + threadIdx.getAndIncrement());
            t.setDaemon(true);
            return t;
        };
        this.consumerPool = new ThreadPoolExecutor(
                coreSize, maxSize, properties.getKeepAliveSeconds(), TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(1024), factory
        );
        running.set(true);

        for (ConsumerTask task : consumerTasks) {
            for (int i = 0; i < regionSelector.getRegionCount(); i++) {
                String fullName = fullQueueName(task.topic(), i);
                DelayPartitionQueue queue = queueMap.computeIfAbsent(
                        fullName,
                        name -> new DelayPartitionQueue(redissonClient, name)
                );
                consumerPool.submit(() -> consumeLoop(queue, task));
            }
        }
        log.info("Started SpotWave DelayQueueContext with {} consumer tasks across {} isolation regions",
                consumerTasks.size(), regionSelector.getRegionCount());
    }

    private void consumeLoop(DelayPartitionQueue queue, ConsumerTask task) {
        long backoffMs = 200L;
        while (running.get() && !Thread.currentThread().isInterrupted()) {
            try {
                String content = queue.poll(properties.getPollTimeoutMillis(), TimeUnit.MILLISECONDS);
                backoffMs = 200L;
                if (content != null) {
                    task.execute(content);
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception ex) {
                log.error("Error consuming delayed message from [{}]: {}", queue.getQueueName(), ex.getMessage(), ex);
                if (!running.get()) {
                    break;
                }
                try {
                    Thread.sleep(backoffMs);
                    backoffMs = Math.min(backoffMs * 2L, 5000L);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
    }

    @Override
    public void destroy() {
        running.set(false);
        destroyed.set(true);
        if (consumerPool != null) {
            consumerPool.shutdown();
            try {
                if (!consumerPool.awaitTermination(5, TimeUnit.SECONDS)) {
                    consumerPool.shutdownNow();
                }
            } catch (InterruptedException ex) {
                consumerPool.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
        queueMap.values().forEach(queue -> {
            try {
                queue.destroy();
            } catch (Exception ex) {
                log.warn("Failed to destroy delayed queue [{}]: {}", queue.getQueueName(), ex.getMessage());
            }
        });
    }

    private String fullQueueName(String topic, int regionIndex) {
        return properties.getKeyPrefix() + regionSelector.buildPartitionTopic(topic, regionIndex);
    }
}
