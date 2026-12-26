package com.spotwave.parameter.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * Request DTO for creating a standard merchant voucher.
 */
@Data
public class VoucherAddDto implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @NotNull(message = "商户ID不能为空")
    private Long shopId;

    @NotBlank(message = "优惠券标题不能为空")
    private String title;

    private String subTitle;

    private String rules;

    @NotNull(message = "支付金额不能为空")
    @Min(value = 0, message = "支付金额不能为负数")
    private Long payValue;

    @NotNull(message = "抵扣金额不能为空")
    @Min(value = 1, message = "抵扣金额必须大于0")
    private Long actualValue;

    private Integer type = 0;

    private Integer status = 1;
}
