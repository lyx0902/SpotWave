package com.spotwave.ai;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.spotwave.ai.client.OpenAiCompatibleLlmClient;
import com.spotwave.ai.config.WaveAiProperties;
import com.spotwave.ai.memory.RedisConversationMemory;
import com.spotwave.ai.model.AiChatRequestDto;
import com.spotwave.ai.model.AiChatResponseVo;
import com.spotwave.ai.model.BlogVectorDocument;
import com.spotwave.ai.rag.BlogRagService;
import com.spotwave.ai.service.SpotWaveAiAssistantService;
import com.spotwave.ai.spi.SpotWaveAiDataProvider;
import com.spotwave.ai.tool.AiToolRegistry;
import com.spotwave.common.enums.BaseCode;
import com.spotwave.common.exception.BaseException;
import com.spotwave.redis.ratelimit.core.RateLimitService;
import com.spotwave.redis.ratelimit.model.RateLimitDecision;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WaveAiAssistantTest {

    @Test
    void shouldSupportBlogRagBudgetFilterMultiTurnMemoryAndRateLimit() {
        WaveAiProperties props = new WaveAiProperties();
        props.setEnabled(true);
        props.setProvider("deepseek");
        props.setMaxHistoryRounds(2);

        SpotWaveAiDataProvider dataProvider = new SpotWaveAiDataProvider() {
            @Override
            public List<Map<String, Object>> searchNearbyTopShops(String keyword, Long typeId, Long maxAvgPriceFen, Double x, Double y, int limit) {
                return List.of(
                        Map.of("id", 5L, "name", "林间茶叙 · 宋韵点茶馆", "area", "衡复风貌区", "avgPrice", 9800L, "score", 49)
                );
            }

            @Override
            public List<Map<String, Object>> queryAvailableSeckillVouchers(Long shopId, Long maxPayValueFen, Integer memberLevel) {
                return List.of(
                        Map.of("id", 2001L, "shopId", 1L, "title", "200元炙烤和牛限时秒杀券", "payValue", 9900L, "stock", 100)
                );
            }

            @Override
            public Map<String, Object> queryUserOrdersAndSubscriptions(Long userId) {
                return Map.of("authenticated", true, "orders", List.of(), "subscriptions", List.of());
            }

            @Override
            public List<BlogVectorDocument> loadQualityBlogsForRag() {
                return List.of(
                        BlogVectorDocument.builder().blogId(1L).shopId(1L).shopName("潮汐炙烤屋").area("陆家嘴")
                                .avgPrice(16800L).score(48).liked(128).title("滨江落日和牛").content("露台烧烤聚会").build(),
                        BlogVectorDocument.builder().blogId(3L).shopId(5L).shopName("林间茶叙 · 宋韵点茶馆").area("衡复风貌区")
                                .avgPrice(9800L).score(49).liked(74).title("老洋房安静约会茶馆").content("安静庭院适合约会聊天").build()
                );
            }
        };

        OpenAiCompatibleLlmClient llmClient = new OpenAiCompatibleLlmClient(props);
        BlogRagService ragService = new BlogRagService(llmClient, dataProvider, null);
        assertEquals(2, ragService.reindexAllQualityBlogs());

        RedisConversationMemory memory = new RedisConversationMemory(null, props);
        RateLimitService rateLimitService = mock(RateLimitService.class);
        when(rateLimitService.evaluate(any())).thenReturn(RateLimitDecision.builder().allowed(true).build());

        SpotWaveAiAssistantService service = new SpotWaveAiAssistantService(
                props, llmClient, new AiToolRegistry(dataProvider), ragService, memory, rateLimitService, dataProvider
        );

        // Query with budget <= 150 yuan filters out 168 yuan shop and recommends shopId=5 with /shopDetail/5
        AiChatResponseVo resp = service.chat(1000L, 8, AiChatRequestDto.builder()
                .sessionId("sess-1")
                .message("推荐附近适合约会且人均 150 以内的安静餐厅")
                .build());
        assertFalse(resp.getRecommendedShops().isEmpty());
        assertEquals("/shopDetail/5", resp.getRecommendedShops().get(0).getDetailPath());
        assertTrue(resp.getReply().contains("/shopDetail/5"));
        assertEquals(2, service.getHistory(1000L, "sess-1").size());

        // Rate limit rejection guard
        when(rateLimitService.evaluate(any())).thenReturn(RateLimitDecision.builder().allowed(false).build());
        BaseException rlEx = assertThrows(BaseException.class, () ->
                service.chat(1000L, 8, AiChatRequestDto.builder().message("查一下可抢秒杀券").build()));
        assertEquals(BaseCode.RATE_LIMIT_EXCEEDED.getCode(), rlEx.getCode());

        // Feature toggle disable check
        props.setEnabled(false);
        assertThrows(BaseException.class, () ->
                service.chat(1000L, 8, AiChatRequestDto.builder().message("你好").build()));
    }

    @Test
    void shouldExecuteOpenAiFunctionCallingToolLoop() {
        WaveAiProperties props = new WaveAiProperties();
        props.setProvider("qwen");
        props.setApiKey("test-key");
        assertEquals("https://dashscope.aliyuncs.com/compatible-mode/v1", props.resolveBaseUrl());

        OpenAiCompatibleLlmClient mockLlm = mock(OpenAiCompatibleLlmClient.class);
        JSONObject firstTurnToolCall = JSON.parseObject("""
                {
                  "choices": [{
                    "message": {
                      "role": "assistant",
                      "tool_calls": [{
                        "id": "call_1",
                        "type": "function",
                        "function": {
                          "name": "query_available_seckill_vouchers",
                          "arguments": "{}"
                        }
                      }]
                    }
                  }]
                }
                """);
        JSONObject secondTurnFinal = JSON.parseObject("""
                {
                  "choices": [{
                    "message": {
                      "role": "assistant",
                      "content": "当前可抢：200元炙烤和牛限时秒杀券（/shopDetail/1）。"
                    }
                  }]
                }
                """);
        when(mockLlm.chatCompletion(anyList(), anyList())).thenReturn(firstTurnToolCall, secondTurnFinal);

        SpotWaveAiDataProvider dataProvider = mock(SpotWaveAiDataProvider.class);
        when(dataProvider.queryAvailableSeckillVouchers(any(), any(), any()))
                .thenReturn(List.of(Map.of("id", 2001L, "shopId", 1L, "title", "200元炙烤和牛限时秒杀券", "stock", 100)));
        when(dataProvider.loadQualityBlogsForRag()).thenReturn(List.of());

        SpotWaveAiAssistantService service = new SpotWaveAiAssistantService(
                props, mockLlm, new AiToolRegistry(dataProvider),
                new BlogRagService(mockLlm, dataProvider, null),
                new RedisConversationMemory(null, props),
                null,
                dataProvider
        );

        AiChatResponseVo resp = service.chat(1000L, 8, AiChatRequestDto.builder().message("现在有哪些秒杀券可抢？").build());
        assertTrue(resp.getToolsInvoked().contains(AiToolRegistry.TOOL_SECKILL_VOUCHERS));
        assertTrue(resp.getReply().contains("/shopDetail/1"));
        assertEquals("qwen", resp.getProvider());
    }
}
