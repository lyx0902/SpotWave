package com.spotwave.parameter.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * Scheduled reconciliation execution summary VO.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReconcileSummaryVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Integer scannedCount;
    private Integer matchedCount;
    private Integer compensatedCount;
    private Integer manualRequiredCount;
    private List<String> details;
}
