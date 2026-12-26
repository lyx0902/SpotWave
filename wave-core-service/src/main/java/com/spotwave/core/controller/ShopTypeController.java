package com.spotwave.core.controller;

import com.spotwave.common.result.ApiResult;
import com.spotwave.core.entity.ShopType;
import com.spotwave.core.service.ShopTypeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "商户分类")
@RestController
@RequestMapping("/shop-type")
@RequiredArgsConstructor
public class ShopTypeController {

    private final ShopTypeService shopTypeService;

    @Operation(summary = "获取商户分类列表")
    @GetMapping("/list")
    public ApiResult<List<ShopType>> queryTypeList() {
        return ApiResult.ok(shopTypeService.queryTypeList());
    }
}
