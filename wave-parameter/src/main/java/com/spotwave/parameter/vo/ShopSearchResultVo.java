package com.spotwave.parameter.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * Hybrid search merchant result VO carrying distance and composite function_score relevance (U5).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ShopSearchResultVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long id;
    private String name;
    private Long typeId;
    private String images;
    private String area;
    private String address;
    private Long avgPrice;
    private Integer sold;
    private Integer comments;
    private Integer score;
    private Double distanceKm;
    private Double relevanceScore;
    private String source;
}
