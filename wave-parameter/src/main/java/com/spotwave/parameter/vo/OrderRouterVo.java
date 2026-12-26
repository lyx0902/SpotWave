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
 * Order sharding router response VO resolving orderId -> userId & voucherId & shard topology.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderRouterVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long orderId;
    private Long userId;
    private Long voucherId;
    private String orderDbShard;
    private String orderTableShard;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createTime;
}
