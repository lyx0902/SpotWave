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
 * Inventory reconciliation audit log VO.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReconcileLogVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long id;
    private Long orderId;
    private Long userId;
    private Long voucherId;
    private String messageId;
    private Integer beforeQty;
    private Integer changeQty;
    private Integer afterQty;
    private String traceId;
    private Integer logType;
    private String logTypeDesc;
    private Integer businessType;
    private String businessTypeDesc;
    private Integer reconciliationStatus;
    private String reconciliationStatusDesc;
    private String remark;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createTime;
}
