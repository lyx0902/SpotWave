package com.spotwave.ai.tool;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.spotwave.ai.spi.SpotWaveAiDataProvider;
import lombok.RequiredArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * Declares and executes OpenAI Function Calling tools over live SpotWave business data (U6):
 * 1) {@code search_nearby_top_shops}
 * 2) {@code query_available_seckill_vouchers}
 * 3) {@code query_user_orders_and_subscriptions}
 */
@RequiredArgsConstructor
public class AiToolRegistry {

    public static final String TOOL_NEARBY_SHOPS = "search_nearby_top_shops";
    public static final String TOOL_SECKILL_VOUCHERS = "query_available_seckill_vouchers";
    public static final String TOOL_USER_ORDERS_SUBS = "query_user_orders_and_subscriptions";

    private final SpotWaveAiDataProvider dataProvider;

    public List<Map<String, Object>> getToolSchemas() {
        return List.of(
                functionSchema(
                        TOOL_NEARBY_SHOPS,
                        "按关键词、人均价格上限与地理坐标检索附近高评分 SpotWave 本地商户",
                        Map.of(
                                "keyword", Map.of("type", "string", "description", "商户或品类关键词，如 咖啡、拉面、炙烤、茶馆"),
                                "typeId", Map.of("type", "integer", "description", "可选，商户分类 ID（如 1 美食、2 咖啡茶饮）"),
                                "maxAvgPriceYuan", Map.of("type", "number", "description", "人均消费上限（元），例如 150"),
                                "x", Map.of("type", "number", "description", "用户经度"),
                                "y", Map.of("type", "number", "description", "用户纬度"),
                                "limit", Map.of("type", "integer", "description", "返回条数，默认 5")
                        )
                ),
                functionSchema(
                        TOOL_SECKILL_VOUCHERS,
                        "查询当前处于有效期内且有剩余库存可立即抢购的 SpotWave 秒杀优惠券",
                        Map.of(
                                "shopId", Map.of("type", "integer", "description", "可选，限定查询的商户ID"),
                                "maxPayYuan", Map.of("type", "number", "description", "可选，支付价格上限（元）")
                        )
                ),
                functionSchema(
                        TOOL_USER_ORDERS_SUBS,
                        "只读实时查询当前登录用户的优惠券订单状态及有效的售罄到券提醒订阅。订单和订阅随时可能变更，每次涉及个人订单或订阅的提问与追问都必须实际调用本工具获取最新状态，严禁仅凭历史对话回答或修改订阅",
                        Map.of()
                )
        );
    }

    public String invokeTool(String toolName, String argumentsJson, Long currentUserId,
                             Integer memberLevel, Double defaultX, Double defaultY) {
        if (dataProvider == null) {
            return JSON.toJSONString(Map.of("error", "SpotWave data provider not available"));
        }
        JSONObject args;
        try {
            args = (argumentsJson == null || argumentsJson.isBlank())
                    ? new JSONObject()
                    : JSON.parseObject(argumentsJson);
        } catch (Exception ex) {
            return JSON.toJSONString(Map.of("error", "Invalid tool arguments JSON: " + ex.getMessage()));
        }
        if (args == null) {
            args = new JSONObject();
        }

        try {
            return switch (toolName) {
                case TOOL_NEARBY_SHOPS -> {
                    String kw = args.getString("keyword");
                    Long typeId = args.getLong("typeId");
                    Double maxYuan = args.getDouble("maxAvgPriceYuan");
                    Long maxFen = maxYuan == null ? null : Math.round(maxYuan * 100);
                    Double x = args.getDouble("x") != null ? args.getDouble("x") : defaultX;
                    Double y = args.getDouble("y") != null ? args.getDouble("y") : defaultY;
                    int limit = args.getIntValue("limit", 5);
                    List<Map<String, Object>> shops = dataProvider.searchNearbyTopShops(kw, typeId, maxFen, x, y, limit);
                    yield JSON.toJSONString(shops);
                }
                case TOOL_SECKILL_VOUCHERS -> {
                    Long shopId = args.getLong("shopId");
                    Double maxPayYuan = args.getDouble("maxPayYuan");
                    Long maxPayFen = maxPayYuan == null ? null : Math.round(maxPayYuan * 100);
                    List<Map<String, Object>> vouchers = dataProvider.queryAvailableSeckillVouchers(shopId, maxPayFen, memberLevel);
                    yield JSON.toJSONString(vouchers);
                }
                case TOOL_USER_ORDERS_SUBS -> {
                    if (currentUserId == null || currentUserId <= 0) {
                        yield JSON.toJSONString(Map.of("authenticated", false, "message", "请先登录后查询个人订单与到券订阅"));
                    }
                    yield JSON.toJSONString(dataProvider.queryUserOrdersAndSubscriptions(currentUserId));
                }
                default -> JSON.toJSONString(Map.of("error", "Unsupported tool: " + toolName));
            };
        } catch (Exception ex) {
            return JSON.toJSONString(Map.of("error", "Tool execution failed: " + ex.getMessage()));
        }
    }

    private Map<String, Object> functionSchema(String name, String description, Map<String, Object> properties) {
        return Map.of(
                "type", "function",
                "function", Map.of(
                        "name", name,
                        "description", description,
                        "parameters", Map.of(
                                "type", "object",
                                "properties", properties
                        )
                )
        );
    }
}
