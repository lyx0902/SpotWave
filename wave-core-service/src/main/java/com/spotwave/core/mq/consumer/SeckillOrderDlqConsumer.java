package com.spotwave.core.mq.consumer;

import com.spotwave.common.enums.SeckillOrderOperate;
import com.spotwave.core.mq.message.SeckillOrderMessage;
import com.spotwave.core.service.RollbackAlertService;
import com.spotwave.core.service.VoucherOrderService;
import com.spotwave.mq.common.codec.MessageJsonCodec;
import com.spotwave.mq.common.constant.MqConstants;
import com.spotwave.mq.common.message.MessageExtend;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.context.annotation.Lazy;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * Dead-letter consumer for seckill order topic ensuring defensive rollback verification and alert visibility.
 */
@Slf4j
@Component
public class SeckillOrderDlqConsumer {

    private final VoucherOrderService voucherOrderService;
    private final RollbackAlertService alertService;

    public SeckillOrderDlqConsumer(@Lazy VoucherOrderService voucherOrderService,
                                   RollbackAlertService alertService) {
        this.voucherOrderService = voucherOrderService;
        this.alertService = alertService;
    }

    @KafkaListener(topics = MqConstants.TOPIC_SECKILL_ORDER_DLQ, groupId = "spotwave-seckill-order-dlq-group")
    public void onDeadLetter(ConsumerRecord<String, String> record, Acknowledgment acknowledgment) {
        try {
            MessageExtend<SeckillOrderMessage> envelope =
                    MessageJsonCodec.deserialize(record.value(), SeckillOrderMessage.class);
            SeckillOrderMessage body = envelope == null ? null : envelope.getBody();
            if (body != null) {
                log.error("Processing seckill order DLQ record: orderId={}, userId={}, voucherId={}",
                        body.getOrderId(), body.getUserId(), body.getVoucherId());
                voucherOrderService.rollbackFailedSeckillOrder(
                        body.getOrderId(), body.getUserId(), body.getVoucherId(), body.getTraceId(),
                        SeckillOrderOperate.ROLLBACK_STOCK_AND_USER, "DLQ defensive rollback"
                );
                alertService.notifyReconcileDiscrepancy(
                        body.getVoucherId(), body.getOrderId(), "Seckill order entered DLQ and triggered defensive rollback"
                );
            }
        } catch (Exception ex) {
            log.error("Failed to process seckill order DLQ record key={}: {}", record.key(), ex.getMessage(), ex);
        } finally {
            if (acknowledgment != null) {
                acknowledgment.acknowledge();
            }
        }
    }
}
