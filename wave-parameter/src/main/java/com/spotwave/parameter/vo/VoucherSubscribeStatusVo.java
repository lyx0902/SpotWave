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
 * Voucher restock arrival subscription status VO.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class VoucherSubscribeStatusVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long voucherId;
    private Long userId;
    private Boolean subscribed;
    private Integer status;
    private String statusDesc;
    private Long subscriberCount;
    private String channel;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime subscribeTime;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime notifyTime;
}
