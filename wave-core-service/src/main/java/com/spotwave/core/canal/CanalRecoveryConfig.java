package com.spotwave.core.canal;

import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.common.TopicPartition;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ContainerPostProcessor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.AbstractMessageListenerContainer;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

@Slf4j
@Configuration
public class CanalRecoveryConfig {

    @Bean
    ContainerPostProcessor<String, String, AbstractMessageListenerContainer<String, String>> canalRecovery(
            KafkaTemplate<String, String> template, MeterRegistry registry) {
        var deadLetters = registry.counter("spotwave.canal.dead.letters");
        var publisher = new DeadLetterPublishingRecoverer(template,
                (record, error) -> new TopicPartition(record.topic() + ".dlq", 0));
        publisher.setFailIfSendResultIsError(true);
        var handler = new DefaultErrorHandler((record, error) -> {
            log.error("Canal retries exhausted at {}-{}@{}", record.topic(), record.partition(), record.offset(), error);
            // A failed publication must propagate so the container seeks the source record again.
            publisher.accept(record, error);
            deadLetters.increment();
        }, new FixedBackOff(1000L, 2L));
        handler.setCommitRecovered(true);
        return container -> container.setCommonErrorHandler(handler);
    }
}
