package com.spotwave.parameter.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Voucher order response VO.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class VoucherOrderVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long id;
    private Long userId;
    private Long voucherId;
    private Long shopId;
    private String voucherTitle;
    private Long payValue;
    private Integer payType;
    private Integer status;
    private String statusDesc;
    private Integer reconciliationStatus;
    private String reconciliationStatusDesc;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createTime;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime payTime;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime updateTime;
}
