package com.spotwave.parameter.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * Asynchronous seckill order polling status VO.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderStatusVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long orderId;
    private Long voucherId;
    /**
     * PROCESSING, CONFIRMED, FAILED, CANCELLED.
     */
    private String state;
    private Integer orderStatus;
    private String message;
    private Boolean confirmed;
}
