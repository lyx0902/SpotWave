package com.spotwave.core;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.spotwave.ai.audit.AiAuditAspect;
import com.spotwave.ai.service.SpotWaveAiAssistantService;
import com.spotwave.common.enums.BaseCode;
import com.spotwave.common.exception.BaseException;
import com.spotwave.common.exception.SpotWaveFrameException;
import com.spotwave.core.context.UserHolder;
import com.spotwave.core.controller.AiAssistantController;
import com.spotwave.core.entity.Blog;
import com.spotwave.core.search.ElasticsearchRestClient;
import com.spotwave.core.search.SearchProperties;
import com.spotwave.core.search.SearchQueryDslBuilder;
import com.spotwave.core.search.SearchSyncConsumer;
import com.spotwave.core.search.SearchSyncMessage;
import com.spotwave.core.search.SpotWaveSearchService;
import com.spotwave.core.service.BlogService;
import com.spotwave.core.service.FollowService;
import com.spotwave.core.service.UserInfoService;
import com.spotwave.core.service.UserService;
import com.spotwave.idgen.core.SnowflakeIdGenerator;
import com.spotwave.mq.common.message.MessageExtend;
import com.spotwave.mq.consumer.config.WaveMqConsumerProperties;
import com.spotwave.parameter.dto.HybridSearchDto;
import com.spotwave.parameter.vo.ScrollResultVo;
import com.spotwave.redis.core.RedisCache;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.DefaultTypedTuple;
import org.springframework.data.redis.core.ZSetOperations;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

/**
 * Phase 3 regression tests verifying Elasticsearch DSL/bulk/sync hardening, Feed pagination,
 * Snowflake pre-epoch protection, and AI history authorization.
 */
class Phase3SearchCoreAndAiHardeningTest {

    @AfterEach
    void cleanupContext() {
        UserHolder.removeUser();
    }

    @Test
    void searchDslShouldUseLog2pAndClampDeepPaginationWindow() {
        HybridSearchDto dto = HybridSearchDto.builder()
                .keyword("炙烤")
                .pageNum(2000)
                .pageSize(20)
                .build();
        String dsl = SearchQueryDslBuilder.buildShopSearchDsl(dto);
        JSONObject parsed = JSON.parseObject(dsl);
        int from = parsed.getIntValue("from");
        int size = parsed.getIntValue("size");
        assertTrue(from + size <= 10000, "from + size must stay within ES max_result_window=10000");
        assertTrue(dsl.contains("\"modifier\":\"log2p\""), "Shop search scoring must use log2p so sold=0 never yields 0");
        assertFalse(dsl.contains("\"modifier\":\"log1p\""));
    }

    @Test
    void bulkResponseInspectorShouldDetectItemLevelErrorsEvenOnHttp200() {
        assertFalse(ElasticsearchRestClient.isBulkResponseSuccessful(
                "spotwave_shop", 200, "{\"took\":5,\"errors\":true,\"items\":[{\"index\":{\"status\":400}}]}"
        ));
        assertTrue(ElasticsearchRestClient.isBulkResponseSuccessful(
                "spotwave_shop", 200, "{\"took\":5,\"errors\":false,\"items\":[]}"
        ));
        assertFalse(ElasticsearchRestClient.isBulkResponseSuccessful("spotwave_shop", 503, "{}"));
    }

    @Test
    void searchSyncConsumerShouldThrowWhenElasticsearchSyncFailsSoKafkaRetries() {
        SearchProperties props = new SearchProperties();
        props.setEnabled(true);
        SpotWaveSearchService searchService = mock(SpotWaveSearchService.class);
        when(searchService.syncShopById(101L)).thenReturn(false);

        SearchSyncConsumer consumer = new SearchSyncConsumer(
                mock(RedisCache.class), null, new WaveMqConsumerProperties(), null, props, searchService
        );
        MessageExtend<SearchSyncMessage> msg = MessageExtend.of(
                "spotwave-search-sync", "SHOP:101",
                SearchSyncMessage.builder().entityType("SHOP").entityId(101L).action("UPSERT").build()
        );

        assertThrows(IllegalStateException.class, () -> {
            try {
                var method = SearchSyncConsumer.class.getDeclaredMethod("doConsume", MessageExtend.class);
                method.setAccessible(true);
                method.invoke(consumer, msg);
            } catch (java.lang.reflect.InvocationTargetException ite) {
                if (ite.getCause() instanceof RuntimeException re) {
                    throw re;
                }
                throw new RuntimeException(ite.getCause());
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        });
    }

    @Test
    void followFeedShouldAccumulateOffsetWhenAllItemsShareSameMillisecondTimestamp() {
        RedisCache redisCache = mock(RedisCache.class);
        UserService userService = mock(UserService.class);
        UserInfoService userInfoService = mock(UserInfoService.class);
        FollowService followService = mock(FollowService.class);

        long sameTs = 1770000000000L;
        Set<ZSetOperations.TypedTuple<String>> tuples = new LinkedHashSet<>();
        tuples.add(new DefaultTypedTuple<>("11", (double) sameTs));
        tuples.add(new DefaultTypedTuple<>("12", (double) sameTs));
        when(redisCache.zReverseRangeByScoreWithScores(any(), anyDouble(), anyDouble(), anyLong(), anyLong()))
                .thenReturn(tuples);

        BlogService blogService = spy(new BlogService(redisCache, userService, userInfoService, followService));
        doReturn(List.of(
                Blog.builder().id(11L).userId(1000L).title("b1").build(),
                Blog.builder().id(12L).userId(1000L).title("b2").build()
        )).when(blogService).listByIds(any());
        when(userService.getById(any())).thenReturn(null);

        // Previous offset was 3 at max=sameTs; returned 2 more items with the exact same timestamp -> nextOffset must be 5
        ScrollResultVo<Blog> res = blogService.queryBlogOfFollow(1001L, sameTs, 3);
        assertEquals(sameTs, res.getMinTime());
        assertEquals(5, res.getOffset());
        assertEquals(2, res.getList().size());
    }

    @Test
    void snowflakeShouldRejectClockBeforeEpoch() {
        long futureEpoch = System.currentTimeMillis() + 86_400_000L;
        SnowflakeIdGenerator generator = new SnowflakeIdGenerator(1L, 1L, futureEpoch, 5L);
        SpotWaveFrameException ex = assertThrows(SpotWaveFrameException.class, generator::nextId);
        assertEquals(BaseCode.ID_GENERATOR_ERROR.getCode(), ex.getCode());
    }

    @Test
    void aiHistoryEndpointsShouldRejectUnauthenticatedUsers() {
        AiAssistantController controller = new AiAssistantController(
                mock(SpotWaveAiAssistantService.class),
                mock(AiAuditAspect.class)
        );
        BaseException getEx = assertThrows(BaseException.class, () -> controller.history("sess-1234"));
        assertEquals(BaseCode.UNAUTHORIZED.getCode(), getEx.getCode());

        BaseException delEx = assertThrows(BaseException.class, () -> controller.clearHistory("sess-1234"));
        assertEquals(BaseCode.UNAUTHORIZED.getCode(), delEx.getCode());
    }
}
