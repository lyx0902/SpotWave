package com.spotwave.parameter.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Delay queue payload DTO for dispatching pre-sale 2-minute reminder notifications.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SeckillReminderMessageDto implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private String reminderBatchId;
    private Long voucherId;
    private Long shopId;
    private String shopName;
    private String voucherTitle;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime beginTime;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime scheduleTime;

    private Integer minLevel;
    private String allowedLevels;
    private List<Long> targetUserIds;
    private Integer topBuyerLimit;
}
