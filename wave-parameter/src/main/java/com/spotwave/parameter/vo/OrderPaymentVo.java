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
 * Order payment settlement response VO (U2).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderPaymentVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long orderId;
    private Integer status;
    private String statusDesc;
    private String payTradeNo;
    private Boolean idempotentReplay;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime payTime;
}
