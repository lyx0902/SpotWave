package com.spotwave.parameter.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * Request DTO for adjusting seckill voucher inventory (increase/decrease/reset).
 */
@Data
public class VoucherStockUpdateDto implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @NotNull(message = "优惠券ID不能为空")
    private Long voucherId;

    private Long shopId;

    /**
     * Maps to {@link com.spotwave.common.enums.StockUpdateType#getCode()}.
     */
    @NotNull(message = "库存操作类型不能为空")
    private Integer updateType;

    @NotNull(message = "库存变更数量不能为空")
    @Min(value = 0, message = "库存变更数量不能为负数")
    private Integer quantity;

    private String reason;
}
