package com.spotwave.mq.producer.core;

import com.spotwave.common.enums.BaseCode;
import com.spotwave.common.exception.SpotWaveFrameException;
import com.spotwave.mq.common.codec.MessageJsonCodec;
import com.spotwave.mq.common.message.MessageExtend;
import com.spotwave.mq.producer.config.WaveMqProducerProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Abstract reliable Kafka producer enforcing {@code MessageExtend} wrapping, broker confirmation,
 * and bounded exponential backoff retry.
 */
@Slf4j
public abstract class AbstractProducerHandler<T> {

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final WaveMqProducerProperties properties;

    protected AbstractProducerHandler(KafkaTemplate<String, String> kafkaTemplate,
                                      WaveMqProducerProperties properties) {
        this.kafkaTemplate = kafkaTemplate;
        this.properties = properties == null ? new WaveMqProducerProperties() : properties;
    }

    public abstract String topic();

    /**
     * Synchronously sends a message with exponential backoff retry and broker confirmation.
     */
    public SendResult<String, String> sendSync(String businessKey, T payload) {
        MessageExtend<T> envelope = MessageExtend.of(topic(), businessKey, payload);
        return sendSync(envelope);
    }

    public SendResult<String, String> sendSync(MessageExtend<T> message) {
        message.ensureMessageId();
        if (message.getTopic() == null || message.getTopic().isBlank()) {
            message.setTopic(topic());
        }
        String payloadJson = MessageJsonCodec.serialize(message);
        int maxAttempts = Math.max(1, properties.getMaxRetryAttempts());
        Exception lastError = null;

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                CompletableFuture<SendResult<String, String>> future =
                        kafkaTemplate.send(message.getTopic(), message.getBusinessKey(), payloadJson);
                SendResult<String, String> result = future.get(properties.getSendTimeoutSeconds(), TimeUnit.SECONDS);
                afterSendSuccess(message, result);
                return result;
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                lastError = ex;
                log.warn("Kafka send interrupted for topic={}, messageId={}, key={}",
                        message.getTopic(), message.getMessageId(), message.getBusinessKey());
                break;
            } catch (Exception ex) {
                lastError = ex;
                message.setRetryCount(attempt);
                log.warn("Kafka send attempt {}/{} failed for topic={}, messageId={}, key={}: {}",
                        attempt, maxAttempts, message.getTopic(), message.getMessageId(),
                        message.getBusinessKey(), ex.getMessage());
                if (attempt < maxAttempts) {
                    backoffSleep(attempt);
                }
            }
        }

        afterSendFailure(message, lastError);
        throw new SpotWaveFrameException(BaseCode.MQ_SEND_ERROR, lastError);
    }

    /**
     * Asynchronously sends a message with broker completion callback.
     */
    public CompletableFuture<SendResult<String, String>> sendAsync(String businessKey, T payload) {
        MessageExtend<T> message = MessageExtend.of(topic(), businessKey, payload);
        message.ensureMessageId();
        String payloadJson = MessageJsonCodec.serialize(message);
        CompletableFuture<SendResult<String, String>> future =
                kafkaTemplate.send(message.getTopic(), message.getBusinessKey(), payloadJson);
        future.whenComplete((result, throwable) -> {
            if (throwable != null) {
                afterSendFailure(message, throwable);
            } else {
                afterSendSuccess(message, result);
            }
        });
        return future;
    }

    protected void afterSendSuccess(MessageExtend<T> message, SendResult<String, String> result) {
        log.debug("Kafka message delivered: topic={}, messageId={}, key={}",
                message.getTopic(), message.getMessageId(), message.getBusinessKey());
    }

    protected void afterSendFailure(MessageExtend<T> message, Throwable cause) {
        log.error("Kafka message delivery permanently failed: topic={}, messageId={}, key={}",
                message.getTopic(), message.getMessageId(), message.getBusinessKey(), cause);
    }

    protected void backoffSleep(int attempt) {
        long delay = Math.min(
                properties.getInitialBackoffMs() * (1L << Math.max(0, attempt - 1)),
                properties.getMaxBackoffMs()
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
