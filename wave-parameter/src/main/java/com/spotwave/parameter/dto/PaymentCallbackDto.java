package com.spotwave.parameter.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * Signed payment gateway callback payload for idempotent order settlement (U2).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PaymentCallbackDto implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @NotNull(message = "订单ID不能为空")
    private Long orderId;

    @NotNull(message = "支付方式不能为空")
    private Integer payType;

    @NotBlank(message = "外部支付流水号不能为空")
    private String payTradeNo;

    @NotNull(message = "支付金额不能为空")
    private Long payAmount;

    @NotNull(message = "时间戳不能为空")
    private Long timestamp;

    @NotBlank(message = "随机串不能为空")
    private String nonce;

    @NotBlank(message = "回调签名不能为空")
    private String signature;
}
