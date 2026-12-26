package com.spotwave.parameter.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * Daily top buyer leaderboard entry for a merchant shop.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ShopTopBuyerVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long shopId;
    private Long userId;
    private String nickName;
    private String icon;
    private Integer level;
    private Long orderCount;
    private Integer rank;
    private String statDate;
}
