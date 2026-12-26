package com.spotwave.parameter.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Request DTO for publishing a high-concurrency seckill voucher.
 */
@Data
public class SeckillVoucherAddDto implements Serializable {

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

    private Integer type = 1;

    private Integer status = 1;

    @NotNull(message = "秒杀库存不能为空")
    @Min(value = 1, message = "秒杀库存必须大于0")
    private Integer stock;

    @NotNull(message = "秒杀开始时间不能为空")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime beginTime;

    @NotNull(message = "秒杀结束时间不能为空")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime endTime;

    /**
     * Comma-separated allowed member levels (e.g. "3,5,7"), blank means unconstrained by explicit list.
     */
    private String allowedLevels;

    @Min(value = 0, message = "最低会员等级范围为0-9")
    @Max(value = 9, message = "最低会员等级范围为0-9")
    private Integer minLevel = 0;
}
