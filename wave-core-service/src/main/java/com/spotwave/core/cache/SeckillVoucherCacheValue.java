package com.spotwave.core.cache;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Combined voucher & seckill metadata cached locally in Caffeine with dynamic endTime expiration.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SeckillVoucherCacheValue implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long voucherId;
    private Long shopId;
    private String title;
    private Long payValue;
    private Long actualValue;
    private Integer status;
    private Integer stock;
    private Integer initStock;
    private String allowedLevels;
    private Integer minLevel;
    private LocalDateTime beginTime;
    private LocalDateTime endTime;
}
