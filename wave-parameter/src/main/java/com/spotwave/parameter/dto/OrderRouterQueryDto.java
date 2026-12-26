package com.spotwave.parameter.dto;

import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * Request DTO for resolving order sharding routing metadata by orderId alone.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class OrderRouterQueryDto implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @NotNull(message = "订单ID不能为空")
    private Long orderId;
}
