package com.spotwave.parameter.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * Request DTO for querying voucher orders by orderId, userId, voucherId, or status.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderQueryDto implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long orderId;
    private Long userId;
    private Long voucherId;
    private Integer status;
    @Builder.Default
    private Integer pageNum = 1;
    @Builder.Default
    private Integer pageSize = 10;
}
