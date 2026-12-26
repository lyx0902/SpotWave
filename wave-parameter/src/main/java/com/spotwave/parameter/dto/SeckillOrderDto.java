package com.spotwave.parameter.dto;

import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * Request DTO for submitting a seckill voucher order.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SeckillOrderDto implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @NotNull(message = "优惠券ID不能为空")
    private Long voucherId;

    private String accessToken;

    private String traceId;
}
