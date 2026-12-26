package com.spotwave.core.search;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.spotwave.core.entity.Blog;
import com.spotwave.core.entity.Shop;
import com.spotwave.core.mapper.BlogMapper;
import com.spotwave.core.mapper.ShopMapper;
import com.spotwave.parameter.dto.HybridSearchDto;
import com.spotwave.parameter.vo.ShopSearchResultVo;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ElasticsearchHybridSearchTest {

    @Test
    void dslBuilderShouldGenerateIkMultiMatchGeoDistanceAndFunctionScore() {
        HybridSearchDto dto = HybridSearchDto.builder()
                .keyword("手冲咖啡")
                .typeId(2L)
                .x(121.4452)
                .y(31.2231)
                .radiusKm(5.0)
                .maxAvgPrice(15000L)
                .pageNum(1)
                .pageSize(10)
                .build();

        String dsl = SearchQueryDslBuilder.buildShopSearchDsl(dto);
        JSONObject parsed = JSON.parseObject(dsl);
        JSONObject fs = parsed.getJSONObject("query").getJSONObject("function_score");

        assertEquals("multiply", fs.getString("score_mode"));
        assertTrue(dsl.contains("\"analyzer\":\"ik_smart\""));
        assertTrue(dsl.contains("\"geo_distance\""));
        assertTrue(dsl.contains("\"gauss\""));
        assertTrue(dsl.contains("\"field\":\"score\""));
        assertTrue(dsl.contains("\"field\":\"sold\""));
    }

    @Test
    void searchServiceShouldQueryEsAndGracefullyFallbackWhenDisabled() {
        SearchProperties props = new SearchProperties();
        props.setEnabled(false);
        ElasticsearchRestClient esClient = mock(ElasticsearchRestClient.class);
        ShopMapper shopMapper = mock(ShopMapper.class);
        BlogMapper blogMapper = mock(BlogMapper.class);

        Shop nearShop = Shop.builder()
                .id(2L).name("琥珀手冲咖啡实验室").typeId(2L).area("静安寺")
                .x(121.4452).y(31.2231).avgPrice(4800L).sold(5620).score(49).build();
        Shop farShop = Shop.builder()
                .id(1L).name("潮汐炙烤屋").typeId(1L).area("陆家嘴")
                .x(121.4998).y(31.2397).avgPrice(16800L).sold(3280).score(48).build();

        when(shopMapper.selectList(null)).thenReturn(List.of(farShop, nearShop));
        when(blogMapper.selectList(null)).thenReturn(List.of(
                Blog.builder().id(1L).shopId(2L).title("手冲咖啡探店").content("静安寺安静咖啡馆").liked(96).build()
        ));

        SpotWaveSearchService service = new SpotWaveSearchService(props, esClient, shopMapper, blogMapper);

        // ES disabled -> degrades seamlessly to MySQL + Haversine composite scoring
        List<ShopSearchResultVo> fallback = service.searchShops(HybridSearchDto.builder()
                .keyword("咖啡").x(121.4450).y(31.2230).radiusKm(5.0).maxAvgPrice(10000L).build());
        assertEquals(1, fallback.size());
        assertEquals(2L, fallback.get(0).getId());
        assertEquals("mysql_fallback", fallback.get(0).getSource());

        // Enable ES -> rebuild indices invokes ensureIndex + bulkUpsert
        props.setEnabled(true);
        when(esClient.ensureIndex(anyString(), anyString())).thenReturn(true);
        when(esClient.bulkUpsert(anyString(), anyMap())).thenReturn(true);
        Map<String, Object> rebuild = service.rebuildAllIndices();
        assertEquals(Boolean.TRUE, rebuild.get("success"));
        assertEquals(2, rebuild.get("shopsIndexed"));
        assertEquals(1, rebuild.get("blogsIndexed"));
        verify(esClient).bulkUpsert(eq("spotwave_shop"), anyMap());
        verify(esClient).bulkUpsert(eq("spotwave_blog"), anyMap());
    }
}
