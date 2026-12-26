package com.spotwave.core.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("tb_voucher_reconcile_log")
public class VoucherReconcileLog implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.INPUT)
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
    private Integer businessType;
    private Integer reconciliationStatus;
    private String remark;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
