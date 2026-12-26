package com.spotwave.core.observability;

import com.spotwave.common.enums.SeckillOrderOperate;
import com.spotwave.core.entity.RollbackFailureLog;
import com.spotwave.core.service.RollbackAlertService;
import com.spotwave.mq.common.codec.MessageJsonCodec;
import com.spotwave.mq.common.constant.MqConstants;
import com.spotwave.mq.common.message.MessageExtend;
import com.spotwave.mq.consumer.config.WaveMqConsumerProperties;
import com.spotwave.mq.consumer.core.AbstractConsumerHandler;
import com.spotwave.redis.core.RedisCache;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.Acknowledgment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ObservabilityMetricsTest {

    @Test
    @SuppressWarnings("unchecked")
    void shouldRecordAllSixCustomMetricsAndRespectDisableToggle() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        SpotWaveObservabilityProperties props = new SpotWaveObservabilityProperties();
        props.setEnabled(true);
        SpotWaveMetrics metrics = new SpotWaveMetrics(registry, props);

        metrics.recordSeckillRequest("success");
        metrics.recordSeckillRequest("sold_out");
        metrics.recordSeckillRequest("repeat");
        metrics.recordSeckillRequest("rate_limited");
        metrics.recordSeckillRequest("token_invalid");

        metrics.recordCacheAccess("l1_caffeine");
        metrics.recordCacheAccess("l2_redis");
        metrics.recordCacheAccess("bloom_reject");
        metrics.recordCacheAccess("db_fallback");

        ObjectProvider<MeterRegistry> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(registry);
        RollbackAlertService alertService = new RollbackAlertService(provider);
        alertService.setSpotWaveMetrics(metrics);
        alertService.notifyReconcileDiscrepancy(2001L, 888L, "missing order");
        alertService.notifyRollbackFailure(
                RollbackFailureLog.builder().id(1L).orderId(888L).userId(1000L).voucherId(2001L).reason("err").build(),
                SeckillOrderOperate.ROLLBACK_STOCK_AND_USER
        );

        assertEquals(1.0, registry.counter("spotwave_seckill_request_total", "result", "success").count());
        assertEquals(1.0, registry.counter("spotwave_seckill_request_total", "result", "sold_out").count());
        assertEquals(1.0, registry.counter("spotwave_seckill_request_total", "result", "rate_limited").count());
        assertEquals(1.0, registry.counter("spotwave_seckill_request_total", "result", "token_invalid").count());
        assertEquals(1.0, registry.counter("spotwave_cache_access_total", "layer", "l1_caffeine").count());
        assertEquals(1.0, registry.counter("spotwave_cache_access_total", "layer", "bloom_reject").count());
        assertEquals(1.0, registry.counter("spotwave_reconcile_mismatch_total", "type", "discrepancy").count());
        assertEquals(1.0, registry.counter("spotwave_rollback_failure_total", "operate", "ROLLBACK_STOCK_AND_USER").count());

        // Kafka latency & DLQ counter via AbstractConsumerHandler
        RedisCache redisCache = mock(RedisCache.class);
        when(redisCache.setIfAbsent(any(), anyString(), anyLong(), any())).thenReturn(true);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        WaveMqConsumerProperties mqProps = new WaveMqConsumerProperties();
        mqProps.setMaxConsumeRetries(1);
        mqProps.setInitialRetryBackoffMs(1L);

        AbstractConsumerHandler<String> handler = new AbstractConsumerHandler<>(redisCache, kafkaTemplate, mqProps, registry) {
            @Override
            protected Class<String> payloadType() {
                return String.class;
            }

            @Override
            protected String consumerGroup() {
                return "obs-test-group";
            }

            @Override
            protected void doConsume(MessageExtend<String> message) {
                if ("BOOM".equals(message.getBody())) {
                    throw new IllegalStateException("fail");
                }
            }
        };

        MessageExtend<String> okMsg = MessageExtend.of(MqConstants.TOPIC_SECKILL_ORDER, "k1", "OK");
        handler.handleRecord(new ConsumerRecord<>(MqConstants.TOPIC_SECKILL_ORDER, 0, 0L, "k1", MessageJsonCodec.serialize(okMsg)),
                mock(Acknowledgment.class));
        MessageExtend<String> badMsg = MessageExtend.of(MqConstants.TOPIC_SECKILL_ORDER, "k2", "BOOM");
        handler.handleRecord(new ConsumerRecord<>(MqConstants.TOPIC_SECKILL_ORDER, 0, 1L, "k2", MessageJsonCodec.serialize(badMsg)),
                mock(Acknowledgment.class));

        assertTrue(registry.timer("spotwave_kafka_consume_latency_seconds",
                "topic", MqConstants.TOPIC_SECKILL_ORDER, "group", "obs-test-group", "outcome", "success").count() >= 1);
        assertEquals(1.0, registry.counter("spotwave_kafka_dlq_total",
                "topic", MqConstants.TOPIC_SECKILL_ORDER, "group", "obs-test-group").count());

        // Disable toggle suppresses recording cleanly
        props.setEnabled(false);
        metrics.recordSeckillRequest("success");
        assertEquals(1.0, registry.counter("spotwave_seckill_request_total", "result", "success").count());
    }
}
