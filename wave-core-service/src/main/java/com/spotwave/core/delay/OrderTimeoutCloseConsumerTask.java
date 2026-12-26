package com.spotwave.core.delay;

import com.alibaba.fastjson2.JSON;
import com.spotwave.core.config.OrderTimeoutProperties;
import com.spotwave.core.service.VoucherOrderService;
import com.spotwave.parameter.dto.OrderTimeoutMessageDto;
import com.spotwave.redisson.delay.core.ConsumerTask;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/**
 * Partitioned Redisson delay queue consumer closing unpaid orders after 15 minutes (U2).
 */
@Slf4j
@Component
public class OrderTimeoutCloseConsumerTask implements ConsumerTask {

    public static final String TOPIC = "order_timeout_close";

    private final VoucherOrderService voucherOrderService;
    private final OrderTimeoutProperties properties;

    public OrderTimeoutCloseConsumerTask(@Lazy VoucherOrderService voucherOrderService,
                                         OrderTimeoutProperties properties) {
        this.voucherOrderService = voucherOrderService;
        this.properties = properties;
    }

    @Override
    public String topic() {
        return TOPIC;
    }

    @Override
    public void execute(String content) {
        if (properties != null && !properties.isEnabled()) {
            log.debug("Order timeout auto-close skipped because spotwave.order-timeout.enabled=false");
            return;
        }
        if (content == null || content.isBlank()) {
            return;
        }
        OrderTimeoutMessageDto msg = JSON.parseObject(content, OrderTimeoutMessageDto.class);
        if (msg == null || msg.getOrderId() == null) {
            return;
        }
        boolean closed = voucherOrderService.closeTimeoutOrder(
                msg.getOrderId(), msg.getUserId(), msg.getVoucherId(), msg.getTraceId()
        );
        log.info("Processed 15-min order timeout event: orderId={}, closed={}", msg.getOrderId(), closed);
    }
}
