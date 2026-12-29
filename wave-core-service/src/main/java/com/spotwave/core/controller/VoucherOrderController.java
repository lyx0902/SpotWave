package com.spotwave.core.controller;

import com.spotwave.common.result.ApiResult;
import com.spotwave.core.context.UserHolder;
import com.spotwave.core.entity.RollbackFailureLog;
import com.spotwave.core.security.RequireRole;
import com.spotwave.core.service.ReconciliationTaskService;
import com.spotwave.core.service.RollbackAlertService;
import com.spotwave.core.service.RollbackFailureLogService;
import com.spotwave.core.service.VoucherOrderService;
import com.spotwave.core.service.VoucherReconcileLogService;
import com.spotwave.parameter.dto.OrderCancelDto;
import com.spotwave.parameter.dto.OrderQueryDto;
import com.spotwave.parameter.dto.PaymentCallbackDto;
import com.spotwave.parameter.dto.ReconcileLogQueryDto;
import com.spotwave.parameter.dto.SeckillOrderDto;
import com.spotwave.parameter.vo.OrderPaymentVo;
import com.spotwave.parameter.vo.OrderRouterVo;
import com.spotwave.parameter.vo.OrderStatusVo;
import com.spotwave.parameter.vo.ReconcileLogVo;
import com.spotwave.parameter.vo.ReconcileSummaryVo;
import com.spotwave.parameter.vo.SeckillAccessTokenVo;
import com.spotwave.parameter.vo.VoucherOrderVo;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "秒杀下单、分片查单与对账审计")
@RestController
@RequestMapping("/voucher-order")
@RequiredArgsConstructor
public class VoucherOrderController {

    private final VoucherOrderService voucherOrderService;
    private final VoucherReconcileLogService reconcileLogService;
    private final ReconciliationTaskService reconciliationTaskService;
    private final RollbackFailureLogService rollbackFailureLogService;
    private final RollbackAlertService rollbackAlertService;

    @Operation(summary = "获取秒杀前置资格令牌(seckill_access_token.lua)")
    @PostMapping("/token/{voucherId}")
    public ApiResult<SeckillAccessTokenVo> acquireToken(@PathVariable("voucherId") Long voucherId) {
        return ApiResult.ok(voucherOrderService.acquireAccessToken(UserHolder.getUserId(), voucherId));
    }

    @Operation(summary = "路径参数方式秒杀下单(兼容快捷点击)")
    @PostMapping("/seckill/{voucherId}")
    public ApiResult<Long> seckillByPath(
            @PathVariable("voucherId") Long voucherId,
            @RequestParam(value = "accessToken", required = false) String accessToken) {
        SeckillOrderDto dto = SeckillOrderDto.builder()
                .voucherId(voucherId)
                .accessToken(accessToken)
                .build();
        return ApiResult.ok(voucherOrderService.seckillVoucher(UserHolder.getUserId(), dto));
    }

    @Operation(summary = "提交秒杀下单请求(JSON体)")
    @PostMapping("/seckill")
    public ApiResult<Long> seckill(@Valid @RequestBody SeckillOrderDto dto) {
        return ApiResult.ok(voucherOrderService.seckillVoucher(UserHolder.getUserId(), dto));
    }

    @Operation(summary = "轮询异步秒杀下单最终结果(前端抢购处理中弹窗专用)")
    @GetMapping("/result/{orderId}")
    public ApiResult<OrderStatusVo> pollOrderResult(@PathVariable("orderId") Long orderId) {
        return ApiResult.ok(voucherOrderService.queryOrderStatus(orderId, UserHolder.getUserId()));
    }

    @Operation(summary = "仅凭订单号通过订单路由表精准查单")
    @GetMapping("/{orderId}")
    public ApiResult<VoucherOrderVo> queryByOrderId(@PathVariable("orderId") Long orderId) {
        return ApiResult.ok(voucherOrderService.queryOrderByOrderId(orderId, UserHolder.getUserId()));
    }

    @Operation(summary = "查询订单分片路由映射(tb_voucher_order_router)")
    @GetMapping("/router/{orderId}")
    public ApiResult<OrderRouterVo> queryOrderRouter(@PathVariable("orderId") Long orderId) {
        return ApiResult.ok(voucherOrderService.queryOrderRouter(orderId, UserHolder.getUserId()));
    }

    @Operation(summary = "查询当前用户的订单列表")
    @GetMapping("/my")
    public ApiResult<List<VoucherOrderVo>> myOrders(
            @RequestParam(value = "status", required = false) Integer status) {
        OrderQueryDto query = OrderQueryDto.builder()
                .userId(UserHolder.getUserId())
                .status(status)
                .build();
        return ApiResult.ok(voucherOrderService.queryOrders(query));
    }

    @Operation(summary = "条件查询订单列表")
    @PostMapping("/query")
    public ApiResult<List<VoucherOrderVo>> queryOrders(@RequestBody OrderQueryDto query) {
        query.setUserId(UserHolder.getUserId());
        return ApiResult.ok(voucherOrderService.queryOrders(query));
    }

    @Operation(summary = "取消订单并回补库存与唤醒到券订阅用户")
    @PostMapping("/cancel")
    public ApiResult<VoucherOrderVo> cancelOrder(@Valid @RequestBody OrderCancelDto dto) {
        return ApiResult.ok(voucherOrderService.cancelOrder(UserHolder.getUserId(), dto));
    }

    @Operation(summary = "支付网关回调接口(HMAC-SHA256验签 + 幂等 + CAS UNPAID->PAID)")
    @PostMapping("/pay/callback")
    public ApiResult<OrderPaymentVo> paymentCallback(@Valid @RequestBody PaymentCallbackDto dto) {
        return ApiResult.ok(voucherOrderService.handlePaymentCallback(dto));
    }

    @Operation(summary = "模拟完成订单支付(自动签名触发回调状态机)")
    @PostMapping("/pay/simulate/{orderId}")
    public ApiResult<OrderPaymentVo> simulatePay(
            @PathVariable("orderId") Long orderId,
            @RequestParam(value = "payType", defaultValue = "1") Integer payType) {
        return ApiResult.ok(voucherOrderService.simulatePayOrder(UserHolder.getUserId(), orderId, payType));
    }

    @Operation(summary = "已支付订单退款(CAS PAID->REFUNDED + 库存回补 + 唤醒到券订阅)")
    @PostMapping("/refund/{orderId}")
    public ApiResult<VoucherOrderVo> refundOrder(
            @PathVariable("orderId") Long orderId,
            @RequestParam(value = "reason", required = false) String reason) {
        return ApiResult.ok(voucherOrderService.refundOrder(UserHolder.getUserId(), orderId, reason));
    }

    @Operation(summary = "分页查询秒杀库存对账流水(tb_voucher_reconcile_log)")
    @PostMapping("/reconcile/logs")
    public ApiResult<List<ReconcileLogVo>> queryReconcileLogs(@RequestBody ReconcileLogQueryDto query) {
        query.setUserId(UserHolder.getUserId());
        return ApiResult.ok(reconcileLogService.queryLogs(query));
    }

    @Operation(summary = "手动触发一次全量或单券对账校验与自动补偿")
    @RequireRole({"ADMIN"})
    @PostMapping("/reconcile/run")
    public ApiResult<ReconcileSummaryVo> triggerReconcile(
            @RequestParam(value = "voucherId", required = false) Long voucherId,
            @RequestParam(value = "graceSeconds", defaultValue = "30") Long graceSeconds) {
        if (voucherId != null) {
            return ApiResult.ok(reconciliationTaskService.reconcileSingleVoucher(voucherId, graceSeconds));
        }
        return ApiResult.ok(reconciliationTaskService.reconcileAllActiveVouchers(graceSeconds));
    }

    @Operation(summary = "查询待处理回滚失败审计记录")
    @RequireRole({"ADMIN"})
    @GetMapping("/rollback-failures")
    public ApiResult<List<RollbackFailureLog>> pendingRollbackFailures() {
        return ApiResult.ok(rollbackFailureLogService.listPendingFailures());
    }

    @Operation(summary = "查看最近触发的回滚与对账告警事件")
    @RequireRole({"ADMIN"})
    @GetMapping("/alerts")
    public ApiResult<List<String>> recentAlerts() {
        return ApiResult.ok(rollbackAlertService.getRecentAlerts());
    }
}
