package com.spotwave.ai.service;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.spotwave.ai.audit.AiAuditLog;
import com.spotwave.ai.client.OpenAiCompatibleLlmClient;
import com.spotwave.ai.config.WaveAiProperties;
import com.spotwave.ai.memory.RedisConversationMemory;
import com.spotwave.ai.model.AiChatMessage;
import com.spotwave.ai.model.AiChatRequestDto;
import com.spotwave.ai.model.AiChatResponseVo;
import com.spotwave.ai.model.BlogVectorDocument;
import com.spotwave.ai.rag.BlogRagService;
import com.spotwave.ai.spi.SpotWaveAiDataProvider;
import com.spotwave.ai.tool.AiToolRegistry;
import com.spotwave.common.enums.BaseCode;
import com.spotwave.common.exception.BaseException;
import com.spotwave.redis.ratelimit.core.RateLimitService;
import com.spotwave.redis.ratelimit.enums.RateLimitAlgorithm;
import com.spotwave.redis.ratelimit.enums.RateLimitDimension;
import com.spotwave.redis.ratelimit.model.RateLimitContext;
import com.spotwave.redis.ratelimit.model.RateLimitDecision;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * SpotWave AI local-lifestyle assistant orchestrating:
 * User-level rate limiting -> Redis multi-turn memory -> Discovery Blog RAG ->
 * OpenAI-compatible Function Calling (with local deterministic synthesis fallback) -> AOP audit (U6).
 */
@Slf4j
@RequiredArgsConstructor
public class SpotWaveAiAssistantService {

    private static final String SYSTEM_PROMPT = """
            你是 SpotWave 本地生活智能助手，擅长结合探店笔记 RAG 知识与实时业务工具为用户推荐附近高分商户、
            查询可抢秒杀券与个人订单/到券订阅状态。回答须简洁、真实，推荐商户时务必附带 /shopDetail/{shopId} 跳转路径。
            """;

    private final WaveAiProperties properties;
    private final OpenAiCompatibleLlmClient llmClient;
    private final AiToolRegistry toolRegistry;
    private final BlogRagService blogRagService;
    private final RedisConversationMemory conversationMemory;
    private final RateLimitService rateLimitService;
    private final SpotWaveAiDataProvider dataProvider;

    @AiAuditLog(action = "ai_chat")
    public AiChatResponseVo chat(Long userId, Integer memberLevel, AiChatRequestDto request) {
        if (!properties.isEnabled()) {
            throw new BaseException(BaseCode.FORBIDDEN, "SpotWave AI 智能助手功能当前已通过配置开关关闭");
        }
        if (request == null || request.getMessage() == null || request.getMessage().isBlank()) {
            throw new BaseException(BaseCode.PARAMETER_ERROR, "提问内容不能为空");
        }

        long startMs = System.currentTimeMillis();
        String userKey = userId == null ? "guest" : String.valueOf(userId);
        enforceAiRateLimit(userKey, userId, memberLevel);

        String sessionId = (request.getSessionId() == null || request.getSessionId().isBlank())
                ? "sw-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12)
                : request.getSessionId().trim();
        String userQuestion = request.getMessage().trim();

        // 1. Load multi-turn Redis conversation history
        List<AiChatMessage> history = conversationMemory.getHistory(userKey, sessionId);

        // 2. Semantic RAG retrieval over quality discovery blogs
        List<BlogVectorDocument> ragDocs = blogRagService.searchSemantic(userQuestion, properties.getRagTopK());
        List<String> ragSources = ragDocs.stream()
                .map(d -> "《" + d.getTitle() + "》(" + d.getShopName() + ")")
                .toList();

        List<String> toolsInvoked = new ArrayList<>();
        List<AiChatResponseVo.RecommendedShopCard> recommendedShops = new ArrayList<>();
        for (BlogVectorDocument doc : ragDocs) {
            if (doc.getShopId() != null) {
                recommendedShops.add(AiChatResponseVo.RecommendedShopCard.builder()
                        .shopId(doc.getShopId())
                        .shopName(doc.getShopName())
                        .area(doc.getArea())
                        .avgPrice(doc.getAvgPrice())
                        .score(doc.getScore())
                        .detailPath("/shopDetail/" + doc.getShopId())
                        .reason("精选探店笔记推荐：《" + doc.getTitle() + "》")
                        .build());
            }
        }

        // 3. Build messages for OpenAI-compatible multi-turn Function Calling loop
        List<Map<String, Object>> messages = buildPromptMessages(history, ragDocs, userQuestion);
        String finalReply = executeRemoteFunctionCallingLoop(
                messages, userId, memberLevel, request.getX(), request.getY(), toolsInvoked, recommendedShops
        );

        // 4. Local tool + RAG intelligent synthesis fallback when API key is not configured or remote unavailable
        if (finalReply == null || finalReply.isBlank()) {
            finalReply = synthesizeLocallyWithToolsAndRag(
                    userQuestion, userId, memberLevel, request.getX(), request.getY(),
                    ragDocs, toolsInvoked, recommendedShops
            );
        }

        // 5. Persist turn into Redis conversation memory
        conversationMemory.appendTurn(userKey, sessionId, userQuestion, finalReply);

        return AiChatResponseVo.builder()
                .sessionId(sessionId)
                .reply(finalReply)
                .provider(properties.hasRemoteApiKey() ? properties.getProvider() : "spotwave-local-rag")
                .model(properties.hasRemoteApiKey() ? properties.resolveChatModel() : "rag-tool-synthesizer")
                .toolsInvoked(toolsInvoked)
                .recommendedShops(deduplicateShops(recommendedShops))
                .ragSources(ragSources)
                .latencyMs(System.currentTimeMillis() - startMs)
                .build();
    }

    public List<AiChatMessage> getHistory(Long userId, String sessionId) {
        String userKey = userId == null ? "guest" : String.valueOf(userId);
        return conversationMemory.getHistory(userKey, sessionId);
    }

    public void clearHistory(Long userId, String sessionId) {
        String userKey = userId == null ? "guest" : String.valueOf(userId);
        conversationMemory.clear(userKey, sessionId);
    }

    public int reindexRag() {
        return blogRagService.reindexAllQualityBlogs();
    }

    private String executeRemoteFunctionCallingLoop(List<Map<String, Object>> messages,
                                                    Long userId,
                                                    Integer memberLevel,
                                                    Double x,
                                                    Double y,
                                                    List<String> toolsInvoked,
                                                    List<AiChatResponseVo.RecommendedShopCard> recommendedShops) {
        List<Map<String, Object>> schemas = toolRegistry.getToolSchemas();
        for (int round = 0; round < 3; round++) {
            JSONObject resp = llmClient.chatCompletion(messages, schemas);
            if (resp == null) {
                return null;
            }
            JSONArray choices = resp.getJSONArray("choices");
            if (choices == null || choices.isEmpty()) {
                return null;
            }
            JSONObject assistantMsg = choices.getJSONObject(0).getJSONObject("message");
            if (assistantMsg == null) {
                return null;
            }
            JSONArray toolCalls = assistantMsg.getJSONArray("tool_calls");
            if (toolCalls == null || toolCalls.isEmpty()) {
                return assistantMsg.getString("content");
            }

            messages.add(assistantMsg);
            for (int i = 0; i < toolCalls.size(); i++) {
                JSONObject call = toolCalls.getJSONObject(i);
                String callId = call.getString("id");
                JSONObject fn = call.getJSONObject("function");
                String fnName = fn.getString("name");
                String fnArgs = fn.getString("arguments");

                toolsInvoked.add(fnName);
                String toolOutput = toolRegistry.invokeTool(fnName, fnArgs, userId, memberLevel, x, y);
                collectShopCardsFromToolOutput(fnName, toolOutput, recommendedShops);

                Map<String, Object> toolMsg = new LinkedHashMap<>();
                toolMsg.put("role", "tool");
                toolMsg.put("tool_call_id", callId);
                toolMsg.put("name", fnName);
                toolMsg.put("content", toolOutput);
                messages.add(toolMsg);
            }
        }
        return null;
    }

    private String synthesizeLocallyWithToolsAndRag(String question,
                                                    Long userId,
                                                    Integer memberLevel,
                                                    Double x,
                                                    Double y,
                                                    List<BlogVectorDocument> ragDocs,
                                                    List<String> toolsInvoked,
                                                    List<AiChatResponseVo.RecommendedShopCard> recommendedShops) {
        StringBuilder sb = new StringBuilder();
        if (question.contains("订单") || question.contains("订阅") || question.contains("提醒")) {
            toolsInvoked.add(AiToolRegistry.TOOL_USER_ORDERS_SUBS);
            String out = toolRegistry.invokeTool(AiToolRegistry.TOOL_USER_ORDERS_SUBS, "{}", userId, memberLevel, x, y);
            JSONObject obj = JSON.parseObject(out);
            if (Boolean.FALSE.equals(obj.getBoolean("authenticated"))) {
                sb.append("您当前尚未登录，请先登录 SpotWave 账号后再查询个人订单与到券提醒订阅。\n");
            } else {
                JSONArray orders = obj.getJSONArray("orders");
                JSONArray subs = obj.getJSONArray("subscriptions");
                sb.append(String.format("为您查到个人账户共有 %d 笔优惠券订单、%d 条到券提醒订阅。\n",
                        orders == null ? 0 : orders.size(), subs == null ? 0 : subs.size()));
            }
        }

        if (question.contains("秒杀") || question.contains("券") || question.contains("优惠")) {
            toolsInvoked.add(AiToolRegistry.TOOL_SECKILL_VOUCHERS);
            String out = toolRegistry.invokeTool(AiToolRegistry.TOOL_SECKILL_VOUCHERS, "{}", userId, memberLevel, x, y);
            JSONArray vouchers = JSON.parseArray(out);
            if (vouchers != null && !vouchers.isEmpty()) {
                sb.append("当前可抢购的热门秒杀券：\n");
                for (int i = 0; i < Math.min(3, vouchers.size()); i++) {
                    JSONObject v = vouchers.getJSONObject(i);
                    sb.append(String.format("- %s（现价 ¥%.2f，余量 %s 张）-> /shopDetail/%s\n",
                            v.getString("title"),
                            v.getLongValue("payValue") / 100.0,
                            v.get("stock"),
                            v.get("shopId")));
                }
            }
        }

        Long budgetFen = BlogRagService.extractMaxBudgetFen(question);
        if (question.contains("推荐") || question.contains("附近") || question.contains("餐厅")
                || question.contains("咖啡") || question.contains("约会") || question.contains("好店") || sb.isEmpty()) {
            toolsInvoked.add(AiToolRegistry.TOOL_NEARBY_SHOPS);
            JSONObject toolArgs = new JSONObject();
            if (budgetFen != null) {
                toolArgs.put("maxAvgPriceYuan", budgetFen / 100.0);
            }
            toolArgs.put("limit", 4);
            String out = toolRegistry.invokeTool(AiToolRegistry.TOOL_NEARBY_SHOPS, toolArgs.toJSONString(),
                    userId, memberLevel, x, y);
            collectShopCardsFromToolOutput(AiToolRegistry.TOOL_NEARBY_SHOPS, out, recommendedShops);

            List<AiChatResponseVo.RecommendedShopCard> unique = deduplicateShops(recommendedShops);
            if (!unique.isEmpty()) {
                sb.append("结合优质探店笔记与实时商户评分，为您推荐以下好店：\n");
                for (int i = 0; i < Math.min(4, unique.size()); i++) {
                    AiChatResponseVo.RecommendedShopCard card = unique.get(i);
                    sb.append(String.format("%d. %s（%s｜人均 ¥%.0f｜评分 %.1f）详情跳转：%s\n",
                            i + 1,
                            card.getShopName(),
                            card.getArea() == null ? "热门商圈" : card.getArea(),
                            (card.getAvgPrice() == null ? 0L : card.getAvgPrice()) / 100.0,
                            (card.getScore() == null ? 45 : card.getScore()) / 10.0,
                            card.getDetailPath()));
                }
            } else {
                sb.append("暂未检索到完全匹配的本地商户，建议放宽人均预算或切换商圈关键词重试。");
            }
        }
        return sb.toString().trim();
    }

    private void collectShopCardsFromToolOutput(String toolName, String toolOutput,
                                                List<AiChatResponseVo.RecommendedShopCard> collector) {
        if (!AiToolRegistry.TOOL_NEARBY_SHOPS.equals(toolName) || toolOutput == null) {
            return;
        }
        try {
            JSONArray arr = JSON.parseArray(toolOutput);
            if (arr == null) {
                return;
            }
            for (int i = 0; i < arr.size(); i++) {
                JSONObject item = arr.getJSONObject(i);
                Long shopId = item.getLong("id");
                if (shopId == null) {
                    continue;
                }
                collector.add(AiChatResponseVo.RecommendedShopCard.builder()
                        .shopId(shopId)
                        .shopName(item.getString("name"))
                        .area(item.getString("area"))
                        .avgPrice(item.getLong("avgPrice"))
                        .score(item.getInteger("score"))
                        .detailPath("/shopDetail/" + shopId)
                        .reason("高评分实时检索匹配")
                        .build());
            }
        } catch (Exception ignored) {
            // Ignore non-array tool output
        }
    }

    private List<AiChatResponseVo.RecommendedShopCard> deduplicateShops(List<AiChatResponseVo.RecommendedShopCard> cards) {
        Map<Long, AiChatResponseVo.RecommendedShopCard> unique = new LinkedHashMap<>();
        for (AiChatResponseVo.RecommendedShopCard c : cards) {
            if (c.getShopId() != null) {
                unique.putIfAbsent(c.getShopId(), c);
            }
        }
        return new ArrayList<>(unique.values());
    }

    private List<Map<String, Object>> buildPromptMessages(List<AiChatMessage> history,
                                                          List<BlogVectorDocument> ragDocs,
                                                          String userQuestion) {
        List<Map<String, Object>> messages = new ArrayList<>();
        StringBuilder sys = new StringBuilder(SYSTEM_PROMPT);
        if (ragDocs != null && !ragDocs.isEmpty()) {
            sys.append("\n参考探店笔记 RAG 片段：\n");
            for (BlogVectorDocument doc : ragDocs) {
                sys.append(String.format("- [shopId=%d, 商户=%s, 商圈=%s, 人均=%.0f元, 评分=%.1f] %s：%s\n",
                        doc.getShopId(), doc.getShopName(), doc.getArea(),
                        (doc.getAvgPrice() == null ? 0L : doc.getAvgPrice()) / 100.0,
                        (doc.getScore() == null ? 45 : doc.getScore()) / 10.0,
                        doc.getTitle(), doc.getContent()));
            }
        }
        messages.add(Map.of("role", "system", "content", sys.toString()));
        for (AiChatMessage msg : history) {
            messages.add(Map.of("role", msg.getRole(), "content", msg.getContent()));
        }
        messages.add(Map.of("role", "user", "content", userQuestion));
        return messages;
    }

    private void enforceAiRateLimit(String userKey, Long userId, Integer memberLevel) {
        if (rateLimitService == null) {
            return;
        }
        RateLimitDecision decision = rateLimitService.evaluate(RateLimitContext.builder()
                .scene("ai_chat")
                .dimension(RateLimitDimension.USER)
                .subjectKey(userKey)
                .algorithm(RateLimitAlgorithm.SLIDING_WINDOW)
                .limit(Math.max(1, properties.getUserRateLimitPerMinute()))
                .windowSeconds(60)
                .memberLevel(memberLevel)
                .userId(userId)
                .build());
        if (!decision.isAllowed()) {
            throw new BaseException(BaseCode.RATE_LIMIT_EXCEEDED, "AI 助手提问过于频繁，请稍后再试");
        }
    }
}
