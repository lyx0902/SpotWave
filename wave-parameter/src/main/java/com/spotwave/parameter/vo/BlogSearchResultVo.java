package com.spotwave.parameter.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * Hybrid search discovery blog result VO (U5).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BlogSearchResultVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long id;
    private Long shopId;
    private String shopName;
    private Long userId;
    private String title;
    private String contentSnippet;
    private String images;
    private Integer liked;
    private Integer comments;
    private Double distanceKm;
    private Double relevanceScore;
    private String source;
}
