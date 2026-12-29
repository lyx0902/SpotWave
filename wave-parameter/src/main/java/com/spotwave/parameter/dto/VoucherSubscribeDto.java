package com.spotwave.parameter.dto;

import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * Request DTO for subscribing or unsubscribing a sold-out voucher restock reminder.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class VoucherSubscribeDto implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @NotNull(message = "优惠券ID不能为空")
    private Long voucherId;

    private Long shopId;

    /**
     * Notification delivery channel (APP, SMS, SITE_INBOX).
     */
    @Builder.Default
    private String channel = "SITE_INBOX";
}
