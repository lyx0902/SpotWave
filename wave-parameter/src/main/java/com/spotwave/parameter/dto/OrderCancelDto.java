package com.spotwave.parameter.dto;

import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * Request DTO for cancelling an existing voucher order.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderCancelDto implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @NotNull(message = "订单ID不能为空")
    private Long orderId;

    private String reason;
}
