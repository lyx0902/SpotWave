package com.spotwave.mq.producer;

import com.spotwave.mq.common.constant.MqConstants;
import com.spotwave.mq.producer.config.WaveMqProducerProperties;
import com.spotwave.mq.producer.core.AbstractProducerHandler;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AbstractProducerHandlerTest {

    @Test
    @SuppressWarnings("unchecked")
    void shouldRetryWithExponentialBackoffAndSucceed() {
        KafkaTemplate<String, String> template = mock(KafkaTemplate.class);
        SendResult<String, String> mockResult = mock(SendResult.class);
        AtomicInteger calls = new AtomicInteger(0);

        when(template.send(anyString(), anyString(), anyString())).thenAnswer(invocation -> {
            if (calls.incrementAndGet() == 1) {
                CompletableFuture<SendResult<String, String>> failed = new CompletableFuture<>();
                failed.completeExceptionally(new RuntimeException("transient broker timeout"));
                return failed;
            }
            return CompletableFuture.completedFuture(mockResult);
        });

        WaveMqProducerProperties props = new WaveMqProducerProperties();
        props.setMaxRetryAttempts(3);
        props.setInitialBackoffMs(1L);

        AbstractProducerHandler<String> producer = new AbstractProducerHandler<>(template, props) {
            @Override
            public String topic() {
                return MqConstants.TOPIC_SECKILL_ORDER;
            }
        };

        SendResult<String, String> res = producer.sendSync("order-1001", "payload");
        assertNotNull(res);
        assertEquals(2, calls.get());
    }
}
