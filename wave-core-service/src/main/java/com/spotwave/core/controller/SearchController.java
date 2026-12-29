package com.spotwave.core.controller;

import com.spotwave.common.result.ApiResult;
import com.spotwave.core.search.SpotWaveSearchService;
import com.spotwave.core.security.RequireRole;
import com.spotwave.parameter.dto.HybridSearchDto;
import com.spotwave.parameter.vo.BlogSearchResultVo;
import com.spotwave.parameter.vo.ShopSearchResultVo;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@Tag(name = "Elasticsearch 全文与GEO混合搜索 (U5)")
@RestController
@RequestMapping("/search")
@RequiredArgsConstructor
public class SearchController {

    private final SpotWaveSearchService searchService;

    @Operation(summary = "商户多条件全文+GEO混合打分搜索(距离×评分×热度)")
    @PostMapping("/shops")
    public ApiResult<List<ShopSearchResultVo>> searchShops(@RequestBody HybridSearchDto dto) {
        return ApiResult.ok(searchService.searchShops(dto));
    }

    @Operation(summary = "探店笔记全文+GEO混合打分搜索")
    @PostMapping("/blogs")
    public ApiResult<List<BlogSearchResultVo>> searchBlogs(@RequestBody HybridSearchDto dto) {
        return ApiResult.ok(searchService.searchBlogs(dto));
    }

    @Operation(summary = "管理端：全量重建 Elasticsearch 商户与探店索引")
    @RequireRole({"ADMIN"})
    @PostMapping("/admin/rebuild")
    public ApiResult<Map<String, Object>> rebuildIndices() {
        return ApiResult.ok(searchService.rebuildAllIndices());
    }
}
