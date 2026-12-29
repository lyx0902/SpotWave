package com.spotwave.parameter.dto;

import jakarta.validation.constraints.NotEmpty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * Request DTO for batch subscribing to multiple sold-out vouchers.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class VoucherBatchSubscribeDto implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @NotEmpty(message = "优惠券ID列表不能为空")
    private List<Long> voucherIds;

    private Long shopId;

    @Builder.Default
    private String channel = "SITE_INBOX";
}
