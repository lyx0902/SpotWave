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
@TableName("tb_rollback_failure_log")
public class RollbackFailureLog implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.INPUT)
    private Long id;
    private Long orderId;
    private Long userId;
    private Long voucherId;
    private String traceId;
    private Integer operateType;
    private String reason;
    private String payload;
    private Integer retryCount;
    private Integer alertSent;
    private Integer status;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
