package com.spotwave.mq.consumer.core;

import com.spotwave.mq.common.codec.MessageJsonCodec;
import com.spotwave.mq.common.message.MessageExtend;
import com.spotwave.mq.consumer.config.WaveMqConsumerProperties;
import com.spotwave.redis.core.RedisCache;
import com.spotwave.redis.core.RedisKeyBuild;
import com.spotwave.redis.core.RedisKeyManage;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.kafka.support.SendResult;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Abstract idempotent Kafka consumer enforcing manual ACK, Redis {@code messageId} deduplication,
 * bounded exponential backoff retry, and automatic Dead Letter Queue ({@code .dlq}) routing.
 */
@Slf4j
public abstract class AbstractConsumerHandler<T> {

    private final RedisCache redisCache;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final WaveMqConsumerProperties properties;
    private volatile MeterRegistry meterRegistry;

    protected AbstractConsumerHandler(RedisCache redisCache,
                                      KafkaTemplate<String, String> kafkaTemplate,
                                      WaveMqConsumerProperties properties) {
        this(redisCache, kafkaTemplate, properties, null);
    }

    protected AbstractConsumerHandler(RedisCache redisCache,
                                      KafkaTemplate<String, String> kafkaTemplate,
                                      WaveMqConsumerProperties properties,
                                      MeterRegistry meterRegistry) {
        this.redisCache = redisCache;
        this.kafkaTemplate = kafkaTemplate;
        this.properties = properties == null ? new WaveMqConsumerProperties() : properties;
        this.meterRegistry = meterRegistry;
    }

    public void setMeterRegistry(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    protected abstract Class<T> payloadType();

    protected abstract String consumerGroup();

    protected abstract void doConsume(MessageExtend<T> message);

    /**
     * Entrypoint invoked by concrete {@code @KafkaListener} subclasses.
     */
    public void handleRecord(ConsumerRecord<String, String> record, Acknowledgment acknowledgment) {
        if (record == null || record.value() == null || record.value().isBlank()) {
            ackSafely(acknowledgment);
            return;
        }

        MessageExtend<T> message;
        try {
            message = MessageJsonCodec.deserialize(record.value(), payloadType());
        } catch (Exception ex) {
            log.error("Malformed Kafka payload on topic={}, partition={}, offset={}; routing raw record to DLQ",
                    record.topic(), record.partition(), record.offset(), ex);
            routeRawToDlq(record.topic(), record.key(), record.value(), ex);
            ackSafely(acknowledgment);
            return;
        }

        String messageId = message.ensureMessageId();
        RedisKeyBuild dedupKey = RedisKeyBuild.createRedisKey(
                RedisKeyManage.MQ_CONSUME_DEDUP, consumerGroup(), messageId
        );

        if (redisCache != null) {
            long leaseSec = Math.max(5L, properties.getProcessingLeaseSeconds());
            Boolean firstSeen = redisCache.setIfAbsent(
                    dedupKey, "PROCESSING", leaseSec, TimeUnit.SECONDS
            );
            if (!Boolean.TRUE.equals(firstSeen)) {
                log.info("Duplicate Kafka message skipped: group={}, topic={}, messageId={}",
                        consumerGroup(), record.topic(), messageId);
                ackSafely(acknowledgment);
                return;
            }
        }

        int maxRetries = Math.max(1, properties.getMaxConsumeRetries());
        Exception lastFailure = null;
        long startNanos = System.nanoTime();
        for (int attempt = 1; attempt <= maxRetries; attempt++) {
            try {
                doConsume(message);
                if (redisCache != null) {
                    redisCache.set(dedupKey, "DONE", properties.getDedupTtlSeconds(), TimeUnit.SECONDS);
                }
                recordConsumeLatency(record.topic(), "success", System.nanoTime() - startNanos);
                ackSafely(acknowledgment);
                return;
            } catch (Exception ex) {
                lastFailure = ex;
                message.setRetryCount(attempt);
                log.warn("Kafka consume attempt {}/{} failed: group={}, topic={}, messageId={}: {}",
                        attempt, maxRetries, consumerGroup(), record.topic(), messageId, ex.getMessage());
                if (attempt < maxRetries) {
                    backoffSleep(attempt);
                }
            }
        }

        try {
            routeToDlq(record.topic(), message, lastFailure);
            onDeadLetter(message, lastFailure);
        } catch (Exception dlqEx) {
            if (redisCache != null) {
                try {
                    redisCache.delete(dedupKey);
                } catch (Exception ignored) {
                    // Best-effort lease release so broker redelivery can retry
                }
            }
            log.error("Failed to route/finalize DLQ for group={}, topic={}, messageId={}; withholding ACK for redelivery",
                    consumerGroup(), record.topic(), messageId, dlqEx);
            throw dlqEx instanceof RuntimeException runtime ? runtime
                    : new IllegalStateException("DLQ finalization failed", dlqEx);
        }

        if (redisCache != null) {
            redisCache.set(dedupKey, "DLQ", properties.getDedupTtlSeconds(), TimeUnit.SECONDS);
        }
        recordConsumeLatency(record.topic(), "dlq", System.nanoTime() - startNanos);
        ackSafely(acknowledgment);
    }

    protected String resolveDlqTopic(String originTopic) {
        String suffix = properties.getDlqSuffix();
        return originTopic.endsWith(suffix) ? originTopic : originTopic + suffix;
    }

    protected void onDeadLetter(MessageExtend<T> message, Exception cause) {
        log.error("Kafka message moved to DLQ: group={}, topic={}, messageId={}, key={}",
                consumerGroup(), message.getTopic(), message.getMessageId(), message.getBusinessKey(), cause);
    }

    private void routeToDlq(String originTopic, MessageExtend<T> message, Exception cause) {
        incrementDlqCounter(originTopic);
        if (kafkaTemplate == null) {
            return;
        }
        String dlqTopic = resolveDlqTopic(originTopic);
        message.putHeader("dlq.originTopic", originTopic);
        message.putHeader("dlq.consumerGroup", consumerGroup());
        message.putHeader("dlq.errorMessage", cause == null ? "unknown" : String.valueOf(cause.getMessage()));
        CompletableFuture<SendResult<String, String>> future =
                kafkaTemplate.send(dlqTopic, message.getBusinessKey(), MessageJsonCodec.serialize(message));
        awaitDlqFuture(future, dlqTopic, message.getBusinessKey());
    }

    private void routeRawToDlq(String originTopic, String key, String rawPayload, Exception cause) {
        incrementDlqCounter(originTopic);
        if (kafkaTemplate == null) {
            return;
        }
        String dlqTopic = resolveDlqTopic(originTopic);
        MessageExtend<String> wrapper = MessageExtend.of(dlqTopic, key, rawPayload)
                .putHeader("dlq.originTopic", originTopic)
                .putHeader("dlq.errorMessage", cause.getMessage());
        CompletableFuture<SendResult<String, String>> future =
                kafkaTemplate.send(dlqTopic, key, MessageJsonCodec.serialize(wrapper));
        awaitDlqFuture(future, dlqTopic, key);
    }

    private void awaitDlqFuture(CompletableFuture<SendResult<String, String>> future, String dlqTopic, String key) {
        if (future == null) {
            return;
        }
        long timeoutSec = Math.max(1L, properties.getDlqSendTimeoutSeconds());
        try {
            future.get(timeoutSec, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while sending DLQ record to " + dlqTopic + " key=" + key, ex);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to deliver DLQ record to " + dlqTopic + " key=" + key, ex);
        }
    }

    private void recordConsumeLatency(String topic, String outcome, long elapsedNanos) {
        if (meterRegistry == null) {
            return;
        }
        Timer.builder("spotwave_kafka_consume_latency_seconds")
                .description("SpotWave Kafka message consumption latency")
                .tag("topic", topic == null ? "unknown" : topic)
                .tag("group", consumerGroup())
                .tag("outcome", outcome)
                .publishPercentileHistogram()
                .register(meterRegistry)
                .record(Math.max(0L, elapsedNanos), TimeUnit.NANOSECONDS);
    }

    private void incrementDlqCounter(String topic) {
        if (meterRegistry == null) {
            return;
        }
        Counter.builder("spotwave_kafka_dlq_total")
                .description("Total SpotWave Kafka messages routed to DLQ")
                .tag("topic", topic == null ? "unknown" : topic)
                .tag("group", consumerGroup())
                .register(meterRegistry)
                .increment();
    }

    private void ackSafely(Acknowledgment acknowledgment) {
        if (acknowledgment != null) {
            acknowledgment.acknowledge();
        }
    }

    protected void backoffSleep(int attempt) {
        long delay = Math.min(
                properties.getInitialRetryBackoffMs() * (1L << Math.max(0, attempt - 1)),
                properties.getMaxRetryBackoffMs()
        );
        if (delay <= 0L) {
            return;
        }
        try {
            Thread.sleep(delay);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }
}
