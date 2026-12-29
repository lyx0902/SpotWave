package com.spotwave.core.search;

import com.alibaba.fastjson2.JSON;
import com.spotwave.parameter.dto.HybridSearchDto;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds authentic Elasticsearch 8 {@code function_score} + {@code geo_distance} + IK {@code multi_match} DSL
 * combining distance decay × merchant rating × popularity (sold / likes) (U5).
 */
public final class SearchQueryDslBuilder {

    private SearchQueryDslBuilder() {
    }

    private static final int MAX_RESULT_WINDOW = 10_000;

    public static String buildShopSearchDsl(HybridSearchDto dto) {
        int pageSize = dto.getPageSize() == null || dto.getPageSize() < 1 ? 10 : Math.min(dto.getPageSize(), 50);
        int pageNum = dto.getPageNum() == null || dto.getPageNum() < 1 ? 1 : dto.getPageNum();
        int from = Math.min((pageNum - 1) * pageSize, MAX_RESULT_WINDOW - pageSize);

        List<Map<String, Object>> must = new ArrayList<>();
        if (dto.getKeyword() != null && !dto.getKeyword().isBlank()) {
            must.add(Map.of("multi_match", Map.of(
                    "query", dto.getKeyword().trim(),
                    "fields", List.of("name^3", "area^2", "address"),
                    "analyzer", "ik_smart"
            )));
        }

        List<Map<String, Object>> filters = new ArrayList<>();
        if (dto.getTypeId() != null) {
            filters.add(Map.of("term", Map.of("typeId", dto.getTypeId())));
        }
        if (dto.getMaxAvgPrice() != null && dto.getMaxAvgPrice() > 0) {
            filters.add(Map.of("range", Map.of("avgPrice", Map.of("lte", dto.getMaxAvgPrice()))));
        }
        if (dto.getMinScore() != null && dto.getMinScore() > 0) {
            filters.add(Map.of("range", Map.of("score", Map.of("gte", dto.getMinScore()))));
        }
        boolean hasGeo = dto.getX() != null && dto.getY() != null;
        if (hasGeo && dto.getRadiusKm() != null && dto.getRadiusKm() > 0) {
            filters.add(Map.of("geo_distance", Map.of(
                    "distance", dto.getRadiusKm() + "km",
                    "location", Map.of("lat", dto.getY(), "lon", dto.getX())
            )));
        }

        Map<String, Object> boolQuery = new LinkedHashMap<>();
        if (must.isEmpty()) {
            boolQuery.put("must", List.of(Map.of("match_all", Map.of())));
        } else {
            boolQuery.put("must", must);
        }
        if (!filters.isEmpty()) {
            boolQuery.put("filter", filters);
        }

        List<Map<String, Object>> functions = new ArrayList<>();
        if (hasGeo) {
            functions.add(Map.of(
                    "gauss", Map.of("location", Map.of(
                            "origin", Map.of("lat", dto.getY(), "lon", dto.getX()),
                            "scale", "3km",
                            "offset", "0.5km",
                            "decay", 0.5
                    )),
                    "weight", 2.0
            ));
        }
        functions.add(Map.of(
                "field_value_factor", Map.of(
                        "field", "score",
                        "factor", 0.1,
                        "modifier", "none",
                        "missing", 40
                ),
                "weight", 1.5
        ));
        functions.add(Map.of(
                "field_value_factor", Map.of(
                        "field", "sold",
                        "factor", 1.0,
                        "modifier", "log2p",
                        "missing", 0
                ),
                "weight", 1.2
        ));

        Map<String, Object> functionScore = new LinkedHashMap<>();
        functionScore.put("query", Map.of("bool", boolQuery));
        functionScore.put("functions", functions);
        functionScore.put("score_mode", "multiply");
        functionScore.put("boost_mode", "multiply");

        Map<String, Object> root = new LinkedHashMap<>();
        root.put("from", from);
        root.put("size", pageSize);
        root.put("query", Map.of("function_score", functionScore));
        return JSON.toJSONString(root);
    }

    public static String buildBlogSearchDsl(HybridSearchDto dto) {
        int pageSize = dto.getPageSize() == null || dto.getPageSize() < 1 ? 10 : Math.min(dto.getPageSize(), 50);
        int pageNum = dto.getPageNum() == null || dto.getPageNum() < 1 ? 1 : dto.getPageNum();
        int from = Math.min((pageNum - 1) * pageSize, MAX_RESULT_WINDOW - pageSize);

        List<Map<String, Object>> must = new ArrayList<>();
        if (dto.getKeyword() != null && !dto.getKeyword().isBlank()) {
            must.add(Map.of("multi_match", Map.of(
                    "query", dto.getKeyword().trim(),
                    "fields", List.of("title^3", "shopName^2", "content"),
                    "analyzer", "ik_smart"
            )));
        }

        List<Map<String, Object>> filters = new ArrayList<>();
        boolean hasGeo = dto.getX() != null && dto.getY() != null;
        if (hasGeo && dto.getRadiusKm() != null && dto.getRadiusKm() > 0) {
            filters.add(Map.of("geo_distance", Map.of(
                    "distance", dto.getRadiusKm() + "km",
                    "location", Map.of("lat", dto.getY(), "lon", dto.getX())
            )));
        }

        Map<String, Object> boolQuery = new LinkedHashMap<>();
        boolQuery.put("must", must.isEmpty() ? List.of(Map.of("match_all", Map.of())) : must);
        if (!filters.isEmpty()) {
            boolQuery.put("filter", filters);
        }

        List<Map<String, Object>> functions = new ArrayList<>();
        if (hasGeo) {
            functions.add(Map.of(
                    "gauss", Map.of("location", Map.of(
                            "origin", Map.of("lat", dto.getY(), "lon", dto.getX()),
                            "scale", "5km",
                            "decay", 0.5
                    )),
                    "weight", 1.8
            ));
        }
        functions.add(Map.of(
                "field_value_factor", Map.of(
                        "field", "liked",
                        "factor", 1.0,
                        "modifier", "log2p",
                        "missing", 0
                ),
                "weight", 1.5
        ));

        Map<String, Object> functionScore = new LinkedHashMap<>();
        functionScore.put("query", Map.of("bool", boolQuery));
        functionScore.put("functions", functions);
        functionScore.put("score_mode", "multiply");
        functionScore.put("boost_mode", "multiply");

        Map<String, Object> root = new LinkedHashMap<>();
        root.put("from", from);
        root.put("size", pageSize);
        root.put("query", Map.of("function_score", functionScore));
        return JSON.toJSONString(root);
    }
}
