package com.spotwave.ai.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiChatResponseVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private String fallbackReason;
    private String sessionId;
    private String reply;
    private String provider;
    private String model;
    private List<String> toolsInvoked;
    private List<RecommendedShopCard> recommendedShops;
    private List<String> ragSources;
    private Long latencyMs;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RecommendedShopCard implements Serializable {
        @Serial
        private static final long serialVersionUID = 1L;

        private Long shopId;
        private String shopName;
        private String area;
        private Long avgPrice;
        private Integer score;
        private String detailPath;
        private String reason;
    }
}
