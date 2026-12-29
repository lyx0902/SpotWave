package com.spotwave.parameter.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * Multi-condition hybrid full-text + category + GEO search request DTO (U5).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class HybridSearchDto implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private String keyword;
    private Long typeId;
    private Double x;
    private Double y;
    private Double radiusKm;
    private Long maxAvgPrice;
    private Integer minScore;
    @Builder.Default
    private Integer pageNum = 1;
    @Builder.Default
    private Integer pageSize = 10;
}
