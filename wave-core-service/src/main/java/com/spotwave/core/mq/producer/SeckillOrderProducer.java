package com.spotwave.core.mq.producer;

import com.spotwave.core.mq.message.SeckillOrderMessage;
import com.spotwave.mq.common.constant.MqConstants;
import com.spotwave.mq.producer.config.WaveMqProducerProperties;
import com.spotwave.mq.producer.core.AbstractProducerHandler;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

/**
 * Reliable Kafka producer dispatching asynchronous seckill order creation messages.
 */
@Component
public class SeckillOrderProducer extends AbstractProducerHandler<SeckillOrderMessage> {

    public SeckillOrderProducer(KafkaTemplate<String, String> kafkaTemplate,
                                WaveMqProducerProperties properties) {
        super(kafkaTemplate, properties);
    }

    @Override
    public String topic() {
        return MqConstants.TOPIC_SECKILL_ORDER;
    }
}
