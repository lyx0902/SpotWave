package com.spotwave.mq.consumer;

import com.spotwave.mq.common.codec.MessageJsonCodec;
import com.spotwave.mq.common.constant.MqConstants;
import com.spotwave.mq.common.message.MessageExtend;
import com.spotwave.mq.consumer.config.WaveMqConsumerProperties;
import com.spotwave.mq.consumer.core.AbstractConsumerHandler;
import com.spotwave.redis.core.RedisCache;
import com.spotwave.redis.core.RedisKeyBuild;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.Acknowledgment;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AbstractConsumerHandlerTest {

    @Test
    @SuppressWarnings("unchecked")
    void shouldDeduplicateAndRoutePermanentFailuresToDlq() {
        RedisCache redisCache = mock(RedisCache.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        Acknowledgment ack = mock(Acknowledgment.class);

        when(redisCache.setIfAbsent(any(), anyString(), anyLong(), any()))
                .thenReturn(true)
                .thenReturn(false)
                .thenReturn(true);

        WaveMqConsumerProperties props = new WaveMqConsumerProperties();
        props.setMaxConsumeRetries(2);
        props.setInitialRetryBackoffMs(1L);

        AtomicInteger consumed = new AtomicInteger(0);
        AtomicInteger dlqCount = new AtomicInteger(0);

        AbstractConsumerHandler<String> handler = new AbstractConsumerHandler<>(redisCache, kafkaTemplate, props) {
            @Override
            protected Class<String> payloadType() {
                return String.class;
            }

            @Override
            protected String consumerGroup() {
                return "spotwave-test-group";
            }

            @Override
            protected void doConsume(MessageExtend<String> message) {
                if ("FAIL".equals(message.getBody())) {
                    throw new IllegalStateException("simulated consumer failure");
                }
                consumed.incrementAndGet();
            }

            @Override
            protected void onDeadLetter(MessageExtend<String> message, Exception cause) {
                dlqCount.incrementAndGet();
            }
        };

        MessageExtend<String> okMsg = MessageExtend.of(MqConstants.TOPIC_SECKILL_ORDER, "order-1", "OK");
        ConsumerRecord<String, String> okRecord =
                new ConsumerRecord<>(MqConstants.TOPIC_SECKILL_ORDER, 0, 0L, "order-1", MessageJsonCodec.serialize(okMsg));

        // First delivery succeeds
        handler.handleRecord(okRecord, ack);
        // Duplicate delivery is deduplicated and still ACKed
        handler.handleRecord(okRecord, ack);

        assertEquals(1, consumed.get());

        // Failing message retries 2 times then routes to .dlq
        MessageExtend<String> failMsg = MessageExtend.of(MqConstants.TOPIC_SECKILL_ORDER, "order-2", "FAIL");
        ConsumerRecord<String, String> failRecord =
                new ConsumerRecord<>(MqConstants.TOPIC_SECKILL_ORDER, 0, 1L, "order-2", MessageJsonCodec.serialize(failMsg));
        handler.handleRecord(failRecord, ack);

        assertEquals(1, dlqCount.get());
        verify(kafkaTemplate, times(1)).send(eq(MqConstants.TOPIC_SECKILL_ORDER_DLQ), eq("order-2"), anyString());
        verify(ack, times(3)).acknowledge();
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldUseShortProcessingLeaseAndWithholdAckWhenDlqSendFails() {
        RedisCache redisCache = mock(RedisCache.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        Acknowledgment ack = mock(Acknowledgment.class);

        when(redisCache.setIfAbsent(any(), eq("PROCESSING"), eq(45L), eq(TimeUnit.SECONDS))).thenReturn(true);
        when(kafkaTemplate.send(eq(MqConstants.TOPIC_SECKILL_ORDER_DLQ), eq("order-fail"), anyString()))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("broker unavailable")));

        WaveMqConsumerProperties props = new WaveMqConsumerProperties();
        props.setProcessingLeaseSeconds(45L);
        props.setMaxConsumeRetries(1);
        props.setInitialRetryBackoffMs(1L);

        AbstractConsumerHandler<String> handler = new AbstractConsumerHandler<>(redisCache, kafkaTemplate, props) {
            @Override
            protected Class<String> payloadType() {
                return String.class;
            }

            @Override
            protected String consumerGroup() {
                return "spotwave-lease-test";
            }

            @Override
            protected void doConsume(MessageExtend<String> message) {
                throw new IllegalStateException("transient db error");
            }
        };

        MessageExtend<String> msg = MessageExtend.of(MqConstants.TOPIC_SECKILL_ORDER, "order-fail", "PAYLOAD");
        ConsumerRecord<String, String> record = new ConsumerRecord<>(
                MqConstants.TOPIC_SECKILL_ORDER, 0, 5L, "order-fail", MessageJsonCodec.serialize(msg)
        );

        assertThrows(IllegalStateException.class, () -> handler.handleRecord(record, ack));
        verify(redisCache).delete(any(RedisKeyBuild.class));
        verify(ack, never()).acknowledge();
    }
}
