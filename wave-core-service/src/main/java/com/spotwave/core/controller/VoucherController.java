package com.spotwave.core.controller;

import com.spotwave.common.result.ApiResult;
import com.spotwave.core.context.UserHolder;
import com.spotwave.core.entity.SeckillVoucher;
import com.spotwave.core.entity.Voucher;
import com.spotwave.core.security.RequireRole;
import com.spotwave.core.service.AutoIssueVoucherService;
import com.spotwave.core.service.SeckillVoucherService;
import com.spotwave.core.service.ShopTopBuyerService;
import com.spotwave.core.service.VoucherService;
import com.spotwave.parameter.dto.SeckillReminderMessageDto;
import com.spotwave.parameter.dto.SeckillVoucherAddDto;
import com.spotwave.parameter.dto.VoucherAddDto;
import com.spotwave.parameter.dto.VoucherBatchSubscribeDto;
import com.spotwave.parameter.dto.VoucherStockUpdateDto;
import com.spotwave.parameter.dto.VoucherSubscribeDto;
import com.spotwave.parameter.dto.VoucherUpdateDto;
import com.spotwave.parameter.vo.ShopTopBuyerVo;
import com.spotwave.parameter.vo.VoucherSubscribeStatusVo;
import com.spotwave.parameter.vo.VoucherVo;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "优惠券管理、到券订阅与运营榜单")
@RestController
@RequestMapping("/voucher")
@RequiredArgsConstructor
public class VoucherController {

    private final VoucherService voucherService;
    private final SeckillVoucherService seckillVoucherService;
    private final AutoIssueVoucherService autoIssueVoucherService;
    private final ShopTopBuyerService shopTopBuyerService;

    @Operation(summary = "发布普通优惠券")
    @RequireRole({"ADMIN", "MERCHANT"})
    @PostMapping
    public ApiResult<Long> addVoucher(@Valid @RequestBody VoucherAddDto dto) {
        return ApiResult.ok(voucherService.addRegularVoucher(dto));
    }

    @Operation(summary = "发布高并发秒杀优惠券(含预热与开抢前2分钟延迟提醒)")
    @RequireRole({"ADMIN", "MERCHANT"})
    @PostMapping("/seckill")
    public ApiResult<Long> addSeckillVoucher(@Valid @RequestBody SeckillVoucherAddDto dto) {
        return ApiResult.ok(voucherService.addSeckillVoucher(dto));
    }

    @Operation(summary = "修改优惠券与秒杀配置(自动广播本地缓存失效)")
    @RequireRole({"ADMIN", "MERCHANT"})
    @PutMapping
    public ApiResult<VoucherVo> updateVoucher(@Valid @RequestBody VoucherUpdateDto dto) {
        return ApiResult.ok(voucherService.updateVoucher(dto, UserHolder.getUserId()));
    }

    @Operation(summary = "调整秒杀券库存(增/减/重置，补库时自动唤醒到券订阅队列)")
    @RequireRole({"ADMIN", "MERCHANT"})
    @PutMapping("/stock")
    public ApiResult<SeckillVoucher> updateStock(@Valid @RequestBody VoucherStockUpdateDto dto) {
        return ApiResult.ok(seckillVoucherService.updateStock(dto, UserHolder.getUserId()));
    }

    @Operation(summary = "查询指定商户下的全部优惠券")
    @GetMapping("/list/{shopId}")
    public ApiResult<List<VoucherVo>> queryVoucherOfShop(@PathVariable("shopId") Long shopId) {
        return ApiResult.ok(voucherService.queryVoucherOfShop(shopId));
    }

    @Operation(summary = "查询单张优惠券详情")
    @GetMapping("/detail/{voucherId}")
    public ApiResult<VoucherVo> queryVoucherDetail(@PathVariable("voucherId") Long voucherId) {
        return ApiResult.ok(voucherService.queryVoucherDetail(voucherId));
    }

    @Operation(summary = "售罄优惠券到券提醒订阅")
    @PostMapping("/subscribe")
    public ApiResult<VoucherSubscribeStatusVo> subscribe(@Valid @RequestBody VoucherSubscribeDto dto) {
        return ApiResult.ok(autoIssueVoucherService.subscribe(UserHolder.getUserId(), dto));
    }

    @Operation(summary = "取消到券提醒订阅")
    @DeleteMapping("/subscribe/{voucherId}")
    public ApiResult<VoucherSubscribeStatusVo> unsubscribe(@PathVariable("voucherId") Long voucherId) {
        return ApiResult.ok(autoIssueVoucherService.unsubscribe(UserHolder.getUserId(), voucherId));
    }

    @Operation(summary = "批量订阅多张售罄优惠券的到券提醒")
    @PostMapping("/subscribe/batch")
    public ApiResult<List<VoucherSubscribeStatusVo>> batchSubscribe(@Valid @RequestBody VoucherBatchSubscribeDto dto) {
        return ApiResult.ok(autoIssueVoucherService.batchSubscribe(UserHolder.getUserId(), dto));
    }

    @Operation(summary = "查询指定优惠券的订阅状态")
    @GetMapping("/subscribe/status/{voucherId}")
    public ApiResult<VoucherSubscribeStatusVo> subscribeStatus(@PathVariable("voucherId") Long voucherId) {
        return ApiResult.ok(autoIssueVoucherService.getSubscribeStatus(UserHolder.getUserId(), voucherId));
    }

    @Operation(summary = "查询当前用户的全部到券订阅")
    @GetMapping("/subscribe/my")
    public ApiResult<List<VoucherSubscribeStatusVo>> mySubscriptions() {
        return ApiResult.ok(autoIssueVoucherService.listUserSubscriptions(UserHolder.getUserId()));
    }

    @Operation(summary = "手动触发编排指定秒杀券的开抢前2分钟延迟预通知")
    @RequireRole({"ADMIN", "MERCHANT"})
    @PostMapping("/reminder/{voucherId}")
    public ApiResult<SeckillReminderMessageDto> scheduleReminder(
            @PathVariable("voucherId") Long voucherId,
            @RequestParam(value = "targetUserIds", required = false) List<Long> targetUserIds) {
        Voucher voucher = voucherService.getById(voucherId);
        SeckillVoucher sv = seckillVoucherService.getById(voucherId);
        return ApiResult.ok(autoIssueVoucherService.schedulePreSaleReminder(voucher, sv, targetUserIds));
    }

    @Operation(summary = "查询店铺每日Top买家榜单(ZSet)")
    @GetMapping("/top-buyers/{shopId}")
    public ApiResult<List<ShopTopBuyerVo>> dailyTopBuyers(
            @PathVariable("shopId") Long shopId,
            @RequestParam(value = "date", required = false) String date,
            @RequestParam(value = "topN", defaultValue = "10") Integer topN) {
        return ApiResult.ok(shopTopBuyerService.queryDailyTopBuyers(shopId, date, topN));
    }
}
