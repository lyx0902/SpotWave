package com.spotwave.core.controller;

import com.spotwave.common.result.ApiResult;
import com.spotwave.core.entity.Shop;
import com.spotwave.core.security.RequireRole;
import com.spotwave.core.service.ShopService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "本地商户查询与GEO检索")
@RestController
@RequestMapping("/shop")
@RequiredArgsConstructor
public class ShopController {

    private final ShopService shopService;

    @Operation(summary = "按ID查询商户详情(多级缓存)")
    @GetMapping("/{id}")
    public ApiResult<Shop> queryShopById(@PathVariable("id") Long id) {
        return ApiResult.ok(shopService.queryById(id));
    }

    @Operation(summary = "新增商户")
    @RequireRole({"ADMIN", "MERCHANT"})
    @PostMapping
    public ApiResult<Long> saveShop(@RequestBody Shop shop) {
        return ApiResult.ok(shopService.saveShop(shop));
    }

    @Operation(summary = "更新商户并失效缓存")
    @RequireRole({"ADMIN", "MERCHANT"})
    @PutMapping
    public ApiResult<Void> updateShop(@RequestBody Shop shop) {
        shopService.updateShop(shop);
        return ApiResult.ok();
    }

    @Operation(summary = "按分类与GEO坐标分页查询商户")
    @GetMapping("/of/type")
    public ApiResult<List<Shop>> queryShopByType(
            @RequestParam(value = "typeId", required = false) Long typeId,
            @RequestParam(value = "current", defaultValue = "1") Integer current,
            @RequestParam(value = "x", required = false) Double x,
            @RequestParam(value = "y", required = false) Double y,
            @RequestParam(value = "sortBy", required = false) String sortBy) {
        return ApiResult.ok(shopService.queryShopByType(typeId, current, x, y, sortBy));
    }

    @Operation(summary = "按名称关键词搜索商户")
    @GetMapping("/of/name")
    public ApiResult<List<Shop>> queryShopByName(
            @RequestParam(value = "name", required = false) String name,
            @RequestParam(value = "current", defaultValue = "1") Integer current) {
        return ApiResult.ok(shopService.queryShopByName(name, current));
    }
}
