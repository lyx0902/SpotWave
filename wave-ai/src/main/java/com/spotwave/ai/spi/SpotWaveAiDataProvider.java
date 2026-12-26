package com.spotwave.ai.spi;

import com.spotwave.ai.model.BlogVectorDocument;

import java.util.List;
import java.util.Map;

/**
 * SPI implemented by {@code wave-core-service} exposing live local-lifestyle data to {@code wave-ai}
 * Function Calling tools and RAG indexing without introducing circular dependencies (U6).
 */
public interface SpotWaveAiDataProvider {

    /**
     * Tool 1: Searches nearby high-score shops matching keyword, category, and average price ceiling (in fen).
     */
    List<Map<String, Object>> searchNearbyTopShops(String keyword, Long typeId, Long maxAvgPriceFen,
                                                   Double x, Double y, int limit);

    /**
     * Tool 2: Queries currently active & grabbable seckill vouchers.
     */
    List<Map<String, Object>> queryAvailableSeckillVouchers(Long shopId, Long maxPayValueFen, Integer memberLevel);

    /**
     * Tool 3: Queries a user's personal voucher orders and sold-out restock subscriptions.
     */
    Map<String, Object> queryUserOrdersAndSubscriptions(Long userId);

    /**
     * Supplies high-quality discovery blogs joined with shop metadata for RAG vector indexing.
     */
    List<BlogVectorDocument> loadQualityBlogsForRag();
}
