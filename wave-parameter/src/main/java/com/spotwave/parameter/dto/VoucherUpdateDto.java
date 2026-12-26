package com.spotwave.parameter.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Request DTO for updating voucher metadata, status, or seckill schedule.
 */
@Data
public class VoucherUpdateDto implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @NotNull(message = "优惠券ID不能为空")
    private Long voucherId;

    private Long shopId;
    private String title;
    private String subTitle;
    private String rules;
    private Long payValue;
    private Long actualValue;
    private Integer status;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime beginTime;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime endTime;

    private String allowedLevels;

    @Min(value = 0, message = "最低会员等级范围为0-9")
    @Max(value = 9, message = "最低会员等级范围为0-9")
    private Integer minLevel;
}
