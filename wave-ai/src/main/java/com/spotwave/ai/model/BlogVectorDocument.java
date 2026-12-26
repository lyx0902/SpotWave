package com.spotwave.ai.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BlogVectorDocument implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long blogId;
    private Long shopId;
    private String shopName;
    private String area;
    private Long avgPrice;
    private Integer score;
    private Integer liked;
    private String title;
    private String content;
    private double[] embedding;
}
