package com.spotwave.core.service;

import com.alibaba.fastjson2.JSON;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.spotwave.common.constant.LockConstants;
import com.spotwave.common.constant.RepeatExecuteLimitConstants;
import com.spotwave.common.enums.BaseCode;
import com.spotwave.common.enums.BusinessType;
import com.spotwave.common.enums.LogType;
import com.spotwave.common.enums.OrderStatus;
import com.spotwave.common.enums.ReconciliationStatus;
import com.spotwave.common.enums.SeckillOrderOperate;
import com.spotwave.common.exception.BaseException;
import com.spotwave.common.util.DateUtils;
import com.spotwave.core.cache.SeckillVoucherCacheValue;
import com.spotwave.core.cache.SeckillVoucherLocalCache;
import com.spotwave.core.config.OrderTimeoutProperties;
import com.spotwave.core.delay.OrderTimeoutCloseConsumerTask;
import com.spotwave.core.entity.RollbackFailureLog;
import com.spotwave.core.entity.SeckillVoucher;
import com.spotwave.core.entity.Voucher;
import com.spotwave.core.entity.VoucherOrder;
import com.spotwave.core.entity.VoucherOrderRouter;
import com.spotwave.core.mapper.SeckillVoucherMapper;
import com.spotwave.core.mapper.VoucherMapper;
import com.spotwave.core.mapper.VoucherOrderMapper;
import com.spotwave.core.mq.message.SeckillOrderMessage;
import com.spotwave.core.mq.producer.CacheInvalidateProducer;
import com.spotwave.core.mq.producer.SeckillOrderProducer;
import com.spotwave.core.observability.SpotWaveMetrics;
import com.spotwave.idgen.core.SnowflakeIdGenerator;
import com.spotwave.mq.common.message.MessageExtend;
import com.spotwave.parameter.dto.OrderCancelDto;
import com.spotwave.parameter.dto.OrderQueryDto;
import com.spotwave.parameter.dto.OrderTimeoutMessageDto;
import com.spotwave.parameter.dto.PaymentCallbackDto;
import com.spotwave.parameter.dto.SeckillOrderDto;
import com.spotwave.parameter.vo.OrderPaymentVo;
import com.spotwave.parameter.vo.OrderRouterVo;
import com.spotwave.parameter.vo.OrderStatusVo;
import com.spotwave.parameter.vo.SeckillAccessTokenVo;
import com.spotwave.parameter.vo.VoucherOrderVo;
import com.spotwave.redis.core.RedisCache;
import com.spotwave.redis.core.RedisKeyBuild;
import com.spotwave.redis.core.RedisKeyManage;
import com.spotwave.redis.ratelimit.core.RateLimitService;
import com.spotwave.redis.ratelimit.core.SeckillAccessTokenService;
import com.spotwave.redis.ratelimit.enums.RateLimitAlgorithm;
import com.spotwave.redis.ratelimit.enums.RateLimitDimension;
import com.spotwave.redis.ratelimit.model.RateLimitContext;
import com.spotwave.redis.ratelimit.model.RateLimitDecision;
import com.spotwave.redisson.common.enums.LockType;
import com.spotwave.redisson.delay.core.DelayQueueContext;
import com.spotwave.redisson.lock.core.ServiceLockTool;
import com.spotwave.redisson.repeat.annotation.RepeatExecuteLimit;
import cn.hutool.crypto.digest.HMac;
import cn.hutool.crypto.digest.HmacAlgorithm;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scripting.support.ResourceScriptSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Core high-concurrency seckill order engine implementing:
 * Front-loaded access token -> Multi-dimensional rate limit (VIP quota) -> Member level gate ->
 * Atomic Redis Lua deduction & traceLog -> Kafka async sharded order/router/reconcile-log persistence ->
 * Failure rollback Lua + RollbackFailureLog + Alerting -> Order cancellation & subscriber wake-up.
 */
@Slf4j
@Service
public class VoucherOrderService extends ServiceImpl<VoucherOrderMapper, VoucherOrder> {

    private static final long TRACE_TTL_SECONDS = TimeUnit.DAYS.toSeconds(14);
    private static final Pattern SAFE_TRACE_ID_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{1,64}$");
    private static final String DEFAULT_CALLBACK_SECRET = "spotwave-pay-hmac-secret-2026";

    private final RedisCache redisCache;
    private final SnowflakeIdGenerator snowflakeIdGenerator;
    private final SeckillVoucherService seckillVoucherService;
    private final SeckillVoucherMapper seckillVoucherMapper;
    private final VoucherMapper voucherMapper;
    private final UserInfoService userInfoService;
    private final VoucherOrderRouterService orderRouterService;
    private final VoucherReconcileLogService reconcileLogService;
    private final RollbackFailureLogService rollbackFailureLogService;
    private final RollbackAlertService rollbackAlertService;
    private final ShopTopBuyerService shopTopBuyerService;
    private final AutoIssueVoucherService autoIssueVoucherService;
    private final SeckillOrderProducer seckillOrderProducer;
    private final CacheInvalidateProducer cacheInvalidateProducer;
    private final SeckillVoucherLocalCache localCache;
    private final ObjectProvider<RateLimitService> rateLimitServiceProvider;
    private final ObjectProvider<SeckillAccessTokenService> accessTokenServiceProvider;
    private final ObjectProvider<ServiceLockTool> serviceLockToolProvider;
    private SpotWaveMetrics spotWaveMetrics;
    private OrderTimeoutProperties orderTimeoutProperties = new OrderTimeoutProperties();
    private DelayQueueContext delayQueueContext;
    private TransactionTemplate transactionTemplate;

    @Autowired(required = false)
    public void setSpotWaveMetrics(SpotWaveMetrics spotWaveMetrics) {
        this.spotWaveMetrics = spotWaveMetrics;
    }

    @Autowired(required = false)
    public void setOrderTimeoutProperties(OrderTimeoutProperties orderTimeoutProperties) {
        if (orderTimeoutProperties != null) {
            this.orderTimeoutProperties = orderTimeoutProperties;
        }
    }

    @Autowired(required = false)
    public void setDelayQueueContext(DelayQueueContext delayQueueContext) {
        this.delayQueueContext = delayQueueContext;
    }

    @Autowired(required = false)
    public void setTransactionTemplate(TransactionTemplate transactionTemplate) {
        this.transactionTemplate = transactionTemplate;
    }

    private final DefaultRedisScript<List> seckillScript;
    private final DefaultRedisScript<List> rollbackScript;

    public VoucherOrderService(RedisCache redisCache,
                               SnowflakeIdGenerator snowflakeIdGenerator,
                               SeckillVoucherService seckillVoucherService,
                               SeckillVoucherMapper seckillVoucherMapper,
                               VoucherMapper voucherMapper,
                               UserInfoService userInfoService,
                               VoucherOrderRouterService orderRouterService,
                               VoucherReconcileLogService reconcileLogService,
                               RollbackFailureLogService rollbackFailureLogService,
                               RollbackAlertService rollbackAlertService,
                               ShopTopBuyerService shopTopBuyerService,
                               AutoIssueVoucherService autoIssueVoucherService,
                               SeckillOrderProducer seckillOrderProducer,
                               CacheInvalidateProducer cacheInvalidateProducer,
                               SeckillVoucherLocalCache localCache,
                               ObjectProvider<RateLimitService> rateLimitServiceProvider,
                               ObjectProvider<SeckillAccessTokenService> accessTokenServiceProvider,
                               ObjectProvider<ServiceLockTool> serviceLockToolProvider) {
        this.redisCache = redisCache;
        this.snowflakeIdGenerator = snowflakeIdGenerator;
        this.seckillVoucherService = seckillVoucherService;
        this.seckillVoucherMapper = seckillVoucherMapper;
        this.voucherMapper = voucherMapper;
        this.userInfoService = userInfoService;
        this.orderRouterService = orderRouterService;
        this.reconcileLogService = reconcileLogService;
        this.rollbackFailureLogService = rollbackFailureLogService;
        this.rollbackAlertService = rollbackAlertService;
        this.shopTopBuyerService = shopTopBuyerService;
        this.autoIssueVoucherService = autoIssueVoucherService;
        this.seckillOrderProducer = seckillOrderProducer;
        this.cacheInvalidateProducer = cacheInvalidateProducer;
        this.localCache = localCache;
        this.rateLimitServiceProvider = rateLimitServiceProvider;
        this.accessTokenServiceProvider = accessTokenServiceProvider;
        this.serviceLockToolProvider = serviceLockToolProvider;

        this.seckillScript = new DefaultRedisScript<>();
        this.seckillScript.setScriptSource(new ResourceScriptSource(new ClassPathResource("lua/seckillVoucher.lua")));
        this.seckillScript.setResultType(List.class);

        this.rollbackScript = new DefaultRedisScript<>();
        this.rollbackScript.setScriptSource(new ResourceScriptSource(new ClassPathResource("lua/seckillVoucherRollBack.lua")));
        this.rollbackScript.setResultType(List.class);
    }

    /**
     * Step 1: Issues a front-loaded qualification access token after verifying member level and activity rate limits.
     */
    public SeckillAccessTokenVo acquireAccessToken(Long userId, Long voucherId) {
        requireUser(userId);
        if (voucherId == null) throw new BaseException(BaseCode.PARAMETER_ERROR);
        SeckillVoucherCacheValue meta = seckillVoucherService.loadVoucherMeta(voucherId);
        int memberLevel = userInfoService.getMemberLevel(userId);
        enforceRateLimits(userId, voucherId, memberLevel);
        seckillVoucherService.verifyMemberLevelEligibility(meta, memberLevel);

        SeckillAccessTokenService tokenService = accessTokenServiceProvider.getIfAvailable();
        String token = tokenService != null
                ? tokenService.issueToken(voucherId, userId)
                : UUID.randomUUID().toString().replace("-", "");
        long ttlSec = tokenService != null ? tokenService.getAccessTokenTtlSeconds() : 180L;
        return SeckillAccessTokenVo.builder()
                .voucherId(voucherId)
                .accessToken(token)
                .ttlSeconds(ttlSec)
                .expireAtEpochMs(System.currentTimeMillis() + ttlSec * 1000L)
                .build();
    }

    /**
     * Step 2: Submits a high-concurrency seckill voucher order. Returns the generated Snowflake orderId immediately
     * once atomic Redis deduction succeeds and Kafka dispatch is accepted.
     */
    @RepeatExecuteLimit(name = RepeatExecuteLimitConstants.SECKILL_ORDER, keys = {"#userId", "#dto?.voucherId"}, durationTime = 3L)
    public Long seckillVoucher(Long userId, SeckillOrderDto dto) {
        requireUser(userId);
        if (dto == null || dto.getVoucherId() == null) throw new BaseException(BaseCode.PARAMETER_ERROR);
        Long voucherId = dto.getVoucherId();
        String traceId = resolveSafeTraceId(dto.getTraceId());
        int memberLevel = userInfoService.getMemberLevel(userId);

        // 1. Multi-dimensional rate limiting (USER with VIP boost + ACTIVITY without per-user VIP distortion)
        enforceRateLimits(userId, voucherId, memberLevel);

        // 2. Load voucher metadata & verify member tier + activity window BEFORE consuming access token quota
        SeckillVoucherCacheValue meta = seckillVoucherService.loadVoucherMeta(voucherId);
        seckillVoucherService.verifyMemberLevelEligibility(meta, memberLevel);
        verifyVoucherWindowPreCheck(meta);

        // 3. Front-loaded access token verification (only after eligibility checks pass -> prevents quota DoS)
        SeckillAccessTokenService tokenService = accessTokenServiceProvider.getIfAvailable();
        if (tokenService != null) {
            String submittedToken = dto.getAccessToken();
            if (submittedToken == null || submittedToken.isBlank()) {
                submittedToken = tokenService.issueToken(voucherId, userId);
            }
            boolean valid = tokenService.verifyAndConsume(voucherId, userId, submittedToken);
            if (!valid) {
                recordSeckillMetric("token_invalid");
                throw new BaseException(BaseCode.SECKILL_ACCESS_TOKEN_INVALID);
            }
        }

        // 4. Atomic Redis Lua stock deduction + one-per-user guard + traceLog write
        long orderId = snowflakeIdGenerator.nextId();

        List<Object> luaResult = executeSeckillLua(meta, userId, orderId, traceId);
        long resultCode = parseLuaLong(luaResult, 0, -1L);
        if (resultCode == 4L) {
            // Stock key evicted/uninitialized -> single-flight reload from DB under lock and retry Lua once
            meta = reloadVoucherStockSingleFlight(voucherId);
            luaResult = executeSeckillLua(meta, userId, orderId, traceId);
            resultCode = parseLuaLong(luaResult, 0, -1L);
        }
        checkLuaSeckillCode(resultCode);

        int beforeQty = (int) parseLuaLong(luaResult, 1, 0L);
        int afterQty = (int) parseLuaLong(luaResult, 2, 0L);

        // 5. Write PROCESSING status for frontend polling modal
        savePollingStatus(userId, orderId, voucherId, "PROCESSING", OrderStatus.UNPAID.getCode(),
                BaseCode.SECKILL_PROCESSING.getMsg(), false);

        // 6. Dispatch asynchronous sharded order creation via Kafka
        SeckillOrderMessage message = SeckillOrderMessage.builder()
                .orderId(orderId)
                .userId(userId)
                .voucherId(voucherId)
                .shopId(meta.getShopId())
                .traceId(traceId)
                .beforeQty(beforeQty)
                .changeQty(-1)
                .afterQty(afterQty)
                .createTimeMs(System.currentTimeMillis())
                .build();

        try {
            seckillOrderProducer.sendSync(String.valueOf(orderId), message);
        } catch (Exception ex) {
            log.error("Kafka dispatch failed for orderId={}, triggering immediate Redis rollback", orderId, ex);
            rollbackFailedSeckillOrder(orderId, userId, voucherId, traceId,
                    SeckillOrderOperate.ROLLBACK_STOCK_AND_USER, "Kafka send failed: " + ex.getMessage());
            throw new BaseException(BaseCode.MQ_SEND_ERROR, "抢购排队拥挤，已自动释放资格，请重试");
        }
        recordSeckillMetric("success");
        return orderId;
    }

    /**
     * Step 3 (Kafka Consumer): Atomically deducts DB stock and persists sharded order, router, and reconcile log.
     */
    @Transactional(rollbackFor = Exception.class)
    public void createShardedOrderFromMessage(MessageExtend<SeckillOrderMessage> envelope) {
        SeckillOrderMessage msg = envelope.getBody();
        if (msg == null || msg.getOrderId() == null || msg.getUserId() == null || msg.getVoucherId() == null) {
            throw new BaseException(BaseCode.PARAMETER_ERROR);
        }

        // Idempotent DB check via router
        VoucherOrderRouter existingRoute = orderRouterService.findByOrderId(msg.getOrderId());
        if (existingRoute != null) {
            // A delayed duplicate must never turn a closed/refunded order back into CONFIRMED.
            checkOwner(existingRoute, msg.getUserId());
            return;
        }

        // Guard against split-brain phantom orders when reconciliation or Kafka timeout already rolled back Redis
        if (redisCache != null) {
            RedisKeyBuild traceKey = RedisKeyBuild.createRedisKey(RedisKeyManage.SECKILL_TRACE_LOG, msg.getVoucherId());
            Object rollbackMarker = redisCache.hGet(traceKey, msg.getOrderId() + ":rollback");
            if (rollbackMarker != null) {
                log.warn("Aborted delayed order creation because Redis rollback tombstone exists: orderId={}, voucherId={}",
                        msg.getOrderId(), msg.getVoucherId());
                return;
            }
        }

        // Guard one-per-user in sharded DB
        long duplicateActive = lambdaQuery()
                .eq(VoucherOrder::getUserId, msg.getUserId())
                .eq(VoucherOrder::getVoucherId, msg.getVoucherId())
                .in(VoucherOrder::getStatus, List.of(OrderStatus.UNPAID.getCode(), OrderStatus.PAID.getCode(), OrderStatus.VERIFIED.getCode()))
                .count();
        if (duplicateActive > 0) {
            runAfterCommit(() -> {
                savePollingStatus(msg.getUserId(), msg.getOrderId(), msg.getVoucherId(), "FAILED",
                        null, BaseCode.SECKILL_REPEAT_ORDER.getMsg(), false);
                rollbackFailedSeckillOrder(msg.getOrderId(), msg.getUserId(), msg.getVoucherId(),
                        msg.getTraceId(), SeckillOrderOperate.ROLLBACK_STOCK_ONLY,
                        "Duplicate active order blocked at DB layer");
            });
            return;
        }

        int updated = seckillVoucherMapper.deductStock(msg.getVoucherId());
        if (updated <= 0) {
            throw new BaseException(BaseCode.SECKILL_STOCK_NOT_ENOUGH);
        }

        LocalDateTime now = LocalDateTime.now();
        VoucherOrder order = VoucherOrder.builder()
                .id(msg.getOrderId())
                .userId(msg.getUserId())
                .voucherId(msg.getVoucherId())
                .payType(1)
                .status(OrderStatus.UNPAID.getCode())
                .reconciliationStatus(ReconciliationStatus.PENDING.getCode())
                .createTime(now)
                .updateTime(now)
                .build();
        save(order);

        orderRouterService.createRoute(msg.getOrderId(), msg.getUserId(), msg.getVoucherId());

        reconcileLogService.recordLog(
                msg.getOrderId(),
                msg.getUserId(),
                msg.getVoucherId(),
                envelope.getMessageId(),
                msg.getBeforeQty(),
                msg.getChangeQty(),
                msg.getAfterQty(),
                msg.getTraceId(),
                LogType.DEDUCT,
                BusinessType.SECKILL_ORDER,
                ReconciliationStatus.PENDING,
                "Kafka async seckill order persisted"
        );

        runAfterCommit(() -> {
            savePollingStatus(msg.getUserId(), msg.getOrderId(), msg.getVoucherId(), "CONFIRMED",
                    OrderStatus.UNPAID.getCode(), "恭喜您，抢购成功！", true);
            if (msg.getShopId() != null) {
                shopTopBuyerService.recordPurchase(msg.getShopId(), msg.getUserId());
            }
            enqueueOrderTimeoutCloseTask(msg);
        });
    }

    /**
     * Enqueues a delayed auto-close task into the partitioned Redisson delay queue (U2).
     */
    public void enqueueOrderTimeoutCloseTask(SeckillOrderMessage msg) {
        if (orderTimeoutProperties == null || !orderTimeoutProperties.isEnabled() || delayQueueContext == null) {
            return;
        }
        OrderTimeoutMessageDto timeoutPayload = OrderTimeoutMessageDto.builder()
                .orderId(msg.getOrderId())
                .userId(msg.getUserId())
                .voucherId(msg.getVoucherId())
                .shopId(msg.getShopId())
                .traceId(msg.getTraceId())
                .createdAtEpochMs(System.currentTimeMillis())
                .build();
        long delayMinutes = Math.max(1L, orderTimeoutProperties.getTimeoutMinutes());
        delayQueueContext.sendMessage(
                OrderTimeoutCloseConsumerTask.TOPIC,
                String.valueOf(msg.getOrderId()),
                JSON.toJSONString(timeoutPayload),
                delayMinutes,
                TimeUnit.MINUTES
        );
    }

    /**
     * Computes deterministic HMAC-SHA256 signature for payment callback payloads using explicit UTF-8 encoding.
     */
    public String computePaymentSignature(PaymentCallbackDto dto) {
        String secret = resolveCallbackSecret();
        String canonical = dto.getOrderId() + "|" + dto.getPayType() + "|"
                + dto.getPayTradeNo() + "|" + dto.getPayAmount() + "|"
                + dto.getTimestamp() + "|" + dto.getNonce();
        return new HMac(HmacAlgorithm.HmacSHA256, secret.getBytes(StandardCharsets.UTF_8)).digestHex(canonical);
    }

    /**
     * Handles signed payment gateway callbacks idempotently using MySQL CAS {@code UNPAID(1) -> PAID(2)}.
     * Enforces constant-time HMAC verification, timestamp skew, nonce replay guard, amount verification,
     * and distinct-tradeNo duplicate payment detection.
     */
    @Transactional(rollbackFor = Exception.class)
    public OrderPaymentVo handlePaymentCallback(PaymentCallbackDto dto) {
        String expectedSig = computePaymentSignature(dto);
        byte[] expectedBytes = expectedSig.toLowerCase().getBytes(StandardCharsets.UTF_8);
        byte[] actualBytes = dto.getSignature() == null
                ? new byte[0]
                : dto.getSignature().toLowerCase().getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(expectedBytes, actualBytes)) {
            throw new BaseException(BaseCode.FORBIDDEN, "支付回调验签失败");
        }
        long skewSec = Math.abs(DateUtils.currentEpochSecond() - dto.getTimestamp());
        long maxSkew = orderTimeoutProperties == null ? 300L : orderTimeoutProperties.getMaxCallbackSkewSeconds();
        if (maxSkew > 0 && skewSec > maxSkew) {
            throw new BaseException(BaseCode.PARAMETER_ERROR, "支付回调时间戳超出允许偏移窗口");
        }
        if (dto.getPayAmount() == null || dto.getPayAmount() < 0) {
            throw new BaseException(BaseCode.PARAMETER_ERROR, "支付回调金额非法");
        }

        VoucherOrderRouter router = orderRouterService.findByOrderId(dto.getOrderId());
        if (router == null) {
            throw new BaseException(BaseCode.ORDER_NOT_EXIST);
        }
        VoucherOrder order = findShardedOrder(dto.getOrderId(), router.getUserId(), router.getVoucherId());
        if (order == null) {
            throw new BaseException(BaseCode.ORDER_NOT_EXIST);
        }

        Voucher voucher = voucherMapper.selectById(router.getVoucherId());
        if (voucher != null && voucher.getPayValue() != null && !Objects.equals(voucher.getPayValue(), dto.getPayAmount())) {
            throw new BaseException(BaseCode.PARAMETER_ERROR, "支付回调金额与优惠券售价不一致");
        }

        OrderStatus current = OrderStatus.fromCode(order.getStatus());
        // Idempotent replay only when payTradeNo matches; flag distinct external tradeNo as duplicate payment!
        if (current == OrderStatus.PAID) {
            if (order.getPayTradeNo() != null && !order.getPayTradeNo().isBlank()
                    && !order.getPayTradeNo().equals(dto.getPayTradeNo())) {
                rollbackAlertService.notifyReconcileDiscrepancy(order.getVoucherId(), order.getId(),
                        "Duplicate payment with mismatched payTradeNo: existing=" + order.getPayTradeNo()
                                + ", incoming=" + dto.getPayTradeNo());
                throw new BaseException(BaseCode.CONFLICT, "检测到同一订单异笔支付流水，请核实渠道退款");
            }
            return OrderPaymentVo.builder()
                    .orderId(order.getId())
                    .status(OrderStatus.PAID.getCode())
                    .statusDesc(OrderStatus.PAID.getDesc())
                    .payTradeNo(order.getPayTradeNo() == null || order.getPayTradeNo().isBlank() ? dto.getPayTradeNo() : order.getPayTradeNo())
                    .idempotentReplay(Boolean.TRUE)
                    .payTime(order.getPayTime())
                    .build();
        }
        if (current == null || !current.canTransitionTo(OrderStatus.PAID)) {
            throw new BaseException(BaseCode.ORDER_STATUS_INVALID, "订单当前状态[" + (current == null ? order.getStatus() : current.getDesc()) + "]不可支付");
        }

        // Guard against cross-order/cross-trade nonce replay within the callback skew window
        if (redisCache != null && dto.getNonce() != null && !dto.getNonce().isBlank()) {
            RedisKeyBuild nonceKey = RedisKeyBuild.createRedisKey(RedisKeyManage.PAY_CALLBACK_NONCE, dto.getNonce());
            String nonceOwner = dto.getOrderId() + ":" + dto.getPayTradeNo();
            Boolean reserved = redisCache.setIfAbsent(nonceKey, nonceOwner, Math.max(60L, maxSkew * 2), TimeUnit.SECONDS);
            if (!Boolean.TRUE.equals(reserved)) {
                String existingOwner = redisCache.get(nonceKey);
                if (existingOwner != null && !existingOwner.equals(nonceOwner)) {
                    throw new BaseException(BaseCode.CONFLICT, "检测到支付回调 Nonce 重放");
                }
            }
        }

        LocalDateTime payTime = LocalDateTime.now();
        int affected = baseMapper.casPayOrder(
                order.getId(), order.getUserId(), order.getVoucherId(),
                OrderStatus.UNPAID.getCode(), OrderStatus.PAID.getCode(),
                dto.getPayType(), dto.getPayTradeNo(), payTime
        );
        if (affected != 1) {
            VoucherOrder reloaded = findShardedOrder(order.getId(), order.getUserId(), order.getVoucherId());
            if (reloaded != null && OrderStatus.PAID.getCode().equals(reloaded.getStatus())
                    && Objects.equals(reloaded.getPayTradeNo(), dto.getPayTradeNo())) {
                return OrderPaymentVo.builder()
                        .orderId(reloaded.getId())
                        .status(OrderStatus.PAID.getCode())
                        .statusDesc(OrderStatus.PAID.getDesc())
                        .payTradeNo(reloaded.getPayTradeNo())
                        .idempotentReplay(Boolean.TRUE)
                        .payTime(reloaded.getPayTime())
                        .build();
            }
            throw new BaseException(BaseCode.CONFLICT, "支付与关单发生并发冲突，CAS 状态更新未生效");
        }

        runAfterCommit(() -> savePollingStatus(order.getUserId(), order.getId(), order.getVoucherId(), "CONFIRMED",
                OrderStatus.PAID.getCode(), "订单支付成功", true));

        return OrderPaymentVo.builder()
                .orderId(order.getId())
                .status(OrderStatus.PAID.getCode())
                .statusDesc(OrderStatus.PAID.getDesc())
                .payTradeNo(dto.getPayTradeNo())
                .idempotentReplay(Boolean.FALSE)
                .payTime(payTime)
                .build();
    }

    /**
     * Convenience endpoint simulating a signed payment callback for local verification and UI testing.
     */
    @Transactional(rollbackFor = Exception.class)
    public OrderPaymentVo simulatePayOrder(Long currentUserId, Long orderId, Integer payType) {
        if (orderTimeoutProperties != null && !orderTimeoutProperties.isSimulatePayEnabled()) {
            throw new BaseException(BaseCode.FORBIDDEN, "当前环境已关闭模拟支付接口");
        }
        requireUser(currentUserId);
        VoucherOrderRouter router = orderRouterService.findByOrderId(orderId);
        if (router == null) {
            throw new BaseException(BaseCode.ORDER_NOT_EXIST);
        }
        if (!currentUserId.equals(router.getUserId())) {
            throw new BaseException(BaseCode.FORBIDDEN, "无权支付他人订单");
        }
        Voucher voucher = voucherMapper.selectById(router.getVoucherId());
        PaymentCallbackDto callback = PaymentCallbackDto.builder()
                .orderId(orderId)
                .payType(payType == null ? 1 : payType)
                .payTradeNo("SWPAY-" + orderId + "-" + UUID.randomUUID().toString().substring(0, 8))
                .payAmount(voucher == null ? 0L : voucher.getPayValue())
                .timestamp(DateUtils.currentEpochSecond())
                .nonce(UUID.randomUUID().toString().replace("-", "").substring(0, 12))
                .build();
        callback.setSignature(computePaymentSignature(callback));
        return handlePaymentCallback(callback);
    }

    /**
     * Automatically closes an expired unpaid order using strict CAS {@code UNPAID(1) -> TIMEOUT_CLOSED(4)},
     * restores DB & Redis stock + one-per-user eligibility, and wakes up restock subscribers.
     */
    @Transactional(rollbackFor = Exception.class)
    public boolean closeTimeoutOrder(Long orderId, Long userId, Long voucherId, String traceId) {
        VoucherOrder order = findShardedOrder(orderId, userId, voucherId);
        if (order == null) {
            return false;
        }
        OrderStatus current = OrderStatus.fromCode(order.getStatus());
        if (current != OrderStatus.UNPAID || !current.canTransitionTo(OrderStatus.TIMEOUT_CLOSED)) {
            return false;
        }
        int affected = baseMapper.casCloseOrder(
                orderId, userId, voucherId,
                OrderStatus.UNPAID.getCode(), OrderStatus.TIMEOUT_CLOSED.getCode(),
                LocalDateTime.now()
        );
        if (affected != 1) {
            log.info("Skipped timeout close due to concurrent state transition (CAS affected=0): orderId={}", orderId);
            return false;
        }

        restoreInventoryAndNotify(orderId, userId, voucherId,
                traceId == null ? "timeout-" + orderId : traceId,
                BusinessType.ORDER_TIMEOUT, "超时未支付自动关单并回补库存", "ORDER_TIMEOUT_CLOSE");
        runAfterCommit(() -> savePollingStatus(userId, orderId, voucherId, "TIMEOUT_CLOSED",
                OrderStatus.TIMEOUT_CLOSED.getCode(), "订单超时未支付已自动关闭", false));
        return true;
    }

    /**
     * Refunds a PAID order via strict CAS {@code PAID(2) -> REFUNDED(5)}, restoring stock and waking subscribers.
     */
    @Transactional(rollbackFor = Exception.class)
    public VoucherOrderVo refundOrder(Long currentUserId, Long orderId, String reason) {
        requireUser(currentUserId);
        VoucherOrderRouter router = orderRouterService.findByOrderId(orderId);
        if (router == null) {
            throw new BaseException(BaseCode.ORDER_NOT_EXIST);
        }
        if (!currentUserId.equals(router.getUserId())) {
            throw new BaseException(BaseCode.FORBIDDEN, "无权退款他人订单");
        }
        VoucherOrder order = findShardedOrder(orderId, router.getUserId(), router.getVoucherId());
        if (order == null) {
            throw new BaseException(BaseCode.ORDER_NOT_EXIST);
        }
        OrderStatus current = OrderStatus.fromCode(order.getStatus());
        if (current == null || !current.canTransitionTo(OrderStatus.REFUNDED)) {
            throw new BaseException(BaseCode.ORDER_STATUS_INVALID, "仅已支付订单支持申请退款");
        }
        LocalDateTime refundTime = LocalDateTime.now();
        int affected = baseMapper.casRefundOrder(
                order.getId(), order.getUserId(), order.getVoucherId(),
                OrderStatus.PAID.getCode(), OrderStatus.REFUNDED.getCode(), refundTime
        );
        if (affected != 1) {
            throw new BaseException(BaseCode.CONFLICT, "退款状态更新冲突，请刷新重试");
        }
        order.setStatus(OrderStatus.REFUNDED.getCode());
        order.setRefundTime(refundTime);

        String traceId = "refund-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        restoreInventoryAndNotify(order.getId(), order.getUserId(), order.getVoucherId(), traceId,
                BusinessType.ORDER_CANCEL, reason == null ? "用户申请退款并回补库存" : reason, "ORDER_REFUND");
        runAfterCommit(() -> savePollingStatus(currentUserId, orderId, order.getVoucherId(), "REFUNDED",
                order.getStatus(), "已退款", false));
        return toOrderVo(order);
    }

    public boolean hasActiveOrder(Long userId, Long voucherId) {
        if (userId == null || voucherId == null) {
            return false;
        }
        return lambdaQuery()
                .eq(VoucherOrder::getUserId, userId)
                .eq(VoucherOrder::getVoucherId, voucherId)
                .in(VoucherOrder::getStatus, List.of(
                        OrderStatus.UNPAID.getCode(),
                        OrderStatus.PAID.getCode(),
                        OrderStatus.VERIFIED.getCode()
                ))
                .count() > 0;
    }

    protected VoucherOrder findShardedOrder(Long orderId, Long userId, Long voucherId) {
        if (orderId == null || userId == null || voucherId == null) throw new BaseException(BaseCode.PARAMETER_ERROR);
        return lambdaQuery()
                .eq(VoucherOrder::getId, orderId)
                .eq(VoucherOrder::getUserId, userId)
                .eq(VoucherOrder::getVoucherId, voucherId)
                .one();
    }

    private void restoreInventoryAndNotify(Long orderId,
                                           Long userId,
                                           Long voucherId,
                                           String traceId,
                                           BusinessType businessType,
                                           String remark,
                                           String wakeupSource) {
        if (seckillVoucherMapper.restoreStock(voucherId, 1) != 1) {
            throw new IllegalStateException("Missing inventory row for voucher " + voucherId);
        }
        // The transaction still holds the UPDATE lock. Redis may include other in-flight purchases.
        SeckillVoucher restored = seckillVoucherMapper.selectById(voucherId);
        if (restored == null || restored.getStock() == null || restored.getStock() < 1) {
            throw new IllegalStateException("Invalid restored stock for voucher " + voucherId);
        }
        int afterQty = restored.getStock();
        reconcileLogService.recordLog(
                orderId, userId, voucherId, "", afterQty - 1, 1, afterQty, traceId,
                LogType.CANCEL_RESTORE, businessType, ReconciliationStatus.MATCHED, remark
        );
        Voucher voucher = voucherMapper.selectById(voucherId);
        Long shopId = voucher == null ? null : voucher.getShopId();

        // Execute non-transactional Redis/cache/Kafka/subscriber side effects strictly AFTER DB commit.
        runAfterCommit(() -> {
            try {
                List<Object> result = executeRollbackLua(voucherId, userId, orderId, traceId, SeckillOrderOperate.CANCEL_RESTORE);
                if (parseLuaLong(result, 0, -1L) != 1L) {
                    throw new IllegalStateException("Redis restoration not confirmed");
                }
            } catch (Exception ex) {
                RollbackFailureLog fail = rollbackFailureLogService.recordFailure(
                        orderId, userId, voucherId, traceId,
                        SeckillOrderOperate.CANCEL_RESTORE, ex.getMessage(), Map.of("source", wakeupSource)
                );
                rollbackAlertService.notifyRollbackFailure(fail, SeckillOrderOperate.CANCEL_RESTORE);
                reconcileLogService.markOrderReconciled(orderId, ReconciliationStatus.DISCREPANCY_DETECTED);
            }
            localCache.evict(voucherId);
            cacheInvalidateProducer.broadcastVoucherEvict(voucherId, shopId, wakeupSource, userId);
            SeckillAccessTokenService tokenService = accessTokenServiceProvider == null
                    ? null : accessTokenServiceProvider.getIfAvailable();
            if (tokenService != null) {
                tokenService.restoreQuota(voucherId, 1);
            }
            autoIssueVoucherService.notifySubscribersOnStockAvailable(voucherId, 1, wakeupSource);
        });
    }

    /**
     * Executes {@code seckillVoucherRollBack.lua}; on rollback failure writes {@code tb_rollback_failure_log}
     * and fires {@link RollbackAlertService}.
     */
    public boolean rollbackFailedSeckillOrder(Long orderId,
                                              Long userId,
                                              Long voucherId,
                                              String traceId,
                                              SeckillOrderOperate operate,
                                              String reason) {
        if (operate != SeckillOrderOperate.CANCEL_RESTORE) {
            savePollingStatus(userId, orderId, voucherId, "FAILED", null, "抢购失败：" + reason, false);
        }
        try {
            List<Object> result = executeRollbackLua(voucherId, userId, orderId, traceId, operate);
            if (parseLuaLong(result, 0, -1L) != 1L || result.size() < 3) {
                throw new IllegalStateException("Redis rollback not confirmed");
            }
            localCache.evict(voucherId);
            int before = Math.toIntExact(parseLuaLong(result, 1, -1L));
            int after = Math.toIntExact(parseLuaLong(result, 2, -1L));
            boolean restore = operate == SeckillOrderOperate.CANCEL_RESTORE;
            // -1 means absent/invalidated. A deduplicated replay has no stock delta.
            int delta = before >= 0 && after >= 0 ? after - before : 0;
            reconcileLogService.recordLog(
                    orderId, userId, voucherId, "", before, delta, after, traceId,
                    restore ? LogType.MANUAL_COMPENSATE : LogType.ROLLBACK,
                    restore ? BusinessType.RECONCILIATION : BusinessType.SECKILL_ORDER,
                    ReconciliationStatus.COMPENSATED,
                    "Redis rollback executed: " + reason
            );
            return true;
        } catch (Exception ex) {
            log.error("Critical: Redis rollback Lua failed for orderId={}, voucherId={}", orderId, voucherId, ex);
            Map<String, Object> ctx = new LinkedHashMap<>();
            ctx.put("orderId", orderId);
            ctx.put("userId", userId);
            ctx.put("voucherId", voucherId);
            ctx.put("traceId", traceId);
            ctx.put("originReason", reason);
            ctx.put("rollbackError", ex.getMessage());

            RollbackFailureLog failureLog = rollbackFailureLogService.recordFailure(
                    orderId, userId, voucherId, traceId, operate,
                    "Rollback Lua error: " + ex.getMessage(), ctx
            );
            rollbackAlertService.notifyRollbackFailure(failureLog, operate);
            return false;
        }
    }

    /**
     * Polling endpoint used by the frontend "抢购处理中" dialog to confirm real DB order creation.
     */
    private static void requireUser(Long userId) {
        if (userId == null || userId <= 0) throw new BaseException(BaseCode.UNAUTHORIZED);
    }

    private static void checkOwner(VoucherOrderRouter router, Long userId) {
        if (router.getVoucherId() == null || !userId.equals(router.getUserId())) {
            throw new BaseException(BaseCode.ORDER_NOT_EXIST);
        }
    }

    public OrderStatusVo queryOrderStatus(Long orderId, Long userId) {
        requireUser(userId);
        RedisKeyBuild statusKey = RedisKeyBuild.createRedisKey(RedisKeyManage.SECKILL_ORDER_STATUS, userId + ":" + orderId);
        OrderStatusVo cached = redisCache.getJson(statusKey, OrderStatusVo.class);
        if (cached != null && !"PROCESSING".equals(cached.getState())) {
            return cached;
        }
        VoucherOrderRouter router = orderRouterService.findByOrderId(orderId);
        if (router != null) {
            checkOwner(router, userId);
            VoucherOrder order = lambdaQuery()
                    .eq(VoucherOrder::getId, orderId)
                    .eq(VoucherOrder::getUserId, router.getUserId())
                    .eq(VoucherOrder::getVoucherId, router.getVoucherId())
                    .one();
            if (order != null) {
                OrderStatus state = OrderStatus.fromCode(order.getStatus());
                boolean closed = state == OrderStatus.CANCELLED || state == OrderStatus.TIMEOUT_CLOSED
                        || state == OrderStatus.REFUNDED;
                OrderStatusVo confirmed = OrderStatusVo.builder()
                        .orderId(orderId)
                        .voucherId(order.getVoucherId())
                        .state(closed ? state.name() : "CONFIRMED")
                        .orderStatus(order.getStatus())
                        .message(closed ? state.getDesc() : "恭喜您，抢购成功！")
                        .confirmed(!closed)
                        .build();
                redisCache.setJson(statusKey, confirmed, 24L, TimeUnit.HOURS);
                return confirmed;
            }
        }
        if (cached != null) {
            return cached;
        }
        return OrderStatusVo.builder()
                .orderId(orderId)
                .state("PROCESSING")
                .message(BaseCode.SECKILL_PROCESSING.getMsg())
                .confirmed(Boolean.FALSE)
                .build();
    }

    /**
     * Looks up a sharded order solely by {@code orderId} via {@code tb_voucher_order_router}.
     */
    public VoucherOrderVo queryOrderByOrderId(Long orderId, Long userId) {
        requireUser(userId);
        VoucherOrderRouter router = orderRouterService.findByOrderId(orderId);
        if (router == null) {
            throw new BaseException(BaseCode.ORDER_ROUTER_NOT_EXIST);
        }
        checkOwner(router, userId);
        VoucherOrder order = lambdaQuery()
                .eq(VoucherOrder::getId, orderId)
                .eq(VoucherOrder::getUserId, router.getUserId())
                .eq(VoucherOrder::getVoucherId, router.getVoucherId())
                .one();
        if (order == null) {
            throw new BaseException(BaseCode.ORDER_NOT_EXIST);
        }
        return toOrderVo(order);
    }

    public OrderRouterVo queryOrderRouter(Long orderId, Long userId) {
        requireUser(userId);
        VoucherOrderRouter router = orderRouterService.findByOrderId(orderId);
        if (router == null) {
            throw new BaseException(BaseCode.ORDER_ROUTER_NOT_EXIST);
        }
        checkOwner(router, userId);
        return orderRouterService.toRouterVo(router);
    }

    public List<VoucherOrderVo> queryOrders(OrderQueryDto query) {
        requireUser(query.getUserId());
        if (query.getOrderId() != null) {
            return List.of(queryOrderByOrderId(query.getOrderId(), query.getUserId()));
        }
        List<VoucherOrder> list = lambdaQuery()
                .eq(VoucherOrder::getUserId, query.getUserId())
                .eq(query.getVoucherId() != null, VoucherOrder::getVoucherId, query.getVoucherId())
                .eq(query.getStatus() != null, VoucherOrder::getStatus, query.getStatus())
                .orderByDesc(VoucherOrder::getCreateTime)
                .list();
        return list.stream().map(this::toOrderVo).toList();
    }

    /**
     * Cancels an active order under an OUTER distributed lock (never inside {@code @Transactional}),
     * commits DB CAS status & stock restoration first, then fires post-commit Redis & subscriber updates.
     */
    public VoucherOrderVo cancelOrder(Long currentUserId, OrderCancelDto dto) {
        requireUser(currentUserId);
        ServiceLockTool lockTool = serviceLockToolProvider.getIfAvailable();
        if (lockTool != null) {
            return lockTool.execute(LockType.REENTRANT, LockConstants.SECKILL_ORDER_CANCEL,
                    new String[]{String.valueOf(dto.getOrderId())}, () -> executeCancelInTx(currentUserId, dto));
        }
        return executeCancelInTx(currentUserId, dto);
    }

    private VoucherOrderVo executeCancelInTx(Long currentUserId, OrderCancelDto dto) {
        if (transactionTemplate != null) {
            return transactionTemplate.execute(status -> doCancelOrder(currentUserId, dto));
        }
        return doCancelOrder(currentUserId, dto);
    }

    private VoucherOrderVo doCancelOrder(Long currentUserId, OrderCancelDto dto) {
        VoucherOrderRouter router = orderRouterService.findByOrderId(dto.getOrderId());
        if (router == null) {
            throw new BaseException(BaseCode.ORDER_NOT_EXIST);
        }
        if (!currentUserId.equals(router.getUserId())) {
            throw new BaseException(BaseCode.ORDER_CANCEL_FORBIDDEN);
        }
        VoucherOrder order = lambdaQuery()
                .eq(VoucherOrder::getId, dto.getOrderId())
                .eq(VoucherOrder::getUserId, router.getUserId())
                .eq(VoucherOrder::getVoucherId, router.getVoucherId())
                .one();
        if (order == null) {
            throw new BaseException(BaseCode.ORDER_NOT_EXIST);
        }
        OrderStatus currentStatus = OrderStatus.fromCode(order.getStatus());
        if (currentStatus == null || !currentStatus.canTransitionTo(OrderStatus.CANCELLED)) {
            throw new BaseException(BaseCode.ORDER_STATUS_INVALID, "当前订单状态不可取消");
        }

        LocalDateTime now = LocalDateTime.now();
        int affected = baseMapper.casCloseOrder(
                order.getId(), order.getUserId(), order.getVoucherId(),
                currentStatus.getCode(), OrderStatus.CANCELLED.getCode(), now
        );
        if (affected != 1) {
            throw new BaseException(BaseCode.CONFLICT, "取消订单发生并发状态冲突，请刷新后重试");
        }
        order.setStatus(OrderStatus.CANCELLED.getCode());
        order.setCloseTime(now);
        order.setUpdateTime(now);

        String traceId = "cancel-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        restoreInventoryAndNotify(order.getId(), order.getUserId(), order.getVoucherId(), traceId,
                BusinessType.ORDER_CANCEL,
                dto.getReason() == null ? "用户主动取消订单并释放库存" : dto.getReason(),
                "ORDER_CANCEL");
        runAfterCommit(() -> savePollingStatus(order.getUserId(), order.getId(), order.getVoucherId(), "CANCELLED",
                OrderStatus.CANCELLED.getCode(), "订单已取消", false));
        return toOrderVo(order);
    }

    @SuppressWarnings("unchecked")
    public List<Object> executeSeckillLua(SeckillVoucherCacheValue meta, Long userId, Long orderId, String traceId) {
        RedisKeyBuild stockKey = RedisKeyBuild.createRedisKey(RedisKeyManage.SECKILL_STOCK, meta.getVoucherId());
        RedisKeyBuild userSetKey = RedisKeyBuild.createRedisKey(RedisKeyManage.SECKILL_ORDER_USERS, meta.getVoucherId());
        RedisKeyBuild traceKey = RedisKeyBuild.createRedisKey(RedisKeyManage.SECKILL_TRACE_LOG, meta.getVoucherId());

        return redisCache.executeScript(
                seckillScript,
                Arrays.asList(stockKey.getRelKey(), userSetKey.getRelKey(), traceKey.getRelKey()),
                String.valueOf(meta.getVoucherId()),
                String.valueOf(userId),
                String.valueOf(orderId),
                traceId,
                String.valueOf(meta.getStatus() == null ? 1 : meta.getStatus()),
                String.valueOf(DateUtils.toEpochSecond(meta.getBeginTime())),
                String.valueOf(DateUtils.toEpochSecond(meta.getEndTime())),
                String.valueOf(TRACE_TTL_SECONDS)
        );
    }

    @SuppressWarnings("unchecked")
    public List<Object> executeRollbackLua(Long voucherId, Long userId, Long orderId,
                                           String traceId, SeckillOrderOperate operate) {
        RedisKeyBuild stockKey = RedisKeyBuild.createRedisKey(RedisKeyManage.SECKILL_STOCK, voucherId);
        RedisKeyBuild userSetKey = RedisKeyBuild.createRedisKey(RedisKeyManage.SECKILL_ORDER_USERS, voucherId);
        RedisKeyBuild traceKey = RedisKeyBuild.createRedisKey(RedisKeyManage.SECKILL_TRACE_LOG, voucherId);

        return redisCache.executeScript(
                rollbackScript,
                Arrays.asList(stockKey.getRelKey(), userSetKey.getRelKey(), traceKey.getRelKey()),
                String.valueOf(voucherId),
                String.valueOf(userId),
                String.valueOf(orderId),
                traceId == null ? "" : traceId,
                String.valueOf(operate.getCode()),
                String.valueOf(TRACE_TTL_SECONDS)
        );
    }

    public void checkLuaSeckillCode(long code) {
        if (code == 0L) {
            return;
        }
        switch ((int) code) {
            case 1 -> throw new BaseException(BaseCode.VOUCHER_OFF_SHELF);
            case 2 -> throw new BaseException(BaseCode.SECKILL_NOT_STARTED);
            case 3 -> throw new BaseException(BaseCode.SECKILL_ALREADY_ENDED);
            case 4, 5 -> {
                recordSeckillMetric("sold_out");
                throw new BaseException(BaseCode.SECKILL_STOCK_NOT_ENOUGH);
            }
            case 6 -> {
                recordSeckillMetric("repeat");
                throw new BaseException(BaseCode.SECKILL_REPEAT_ORDER);
            }
            default -> throw new BaseException(BaseCode.REDIS_SCRIPT_ERROR, "秒杀脚本返回异常状态码: " + code);
        }
    }

    private void enforceRateLimits(Long userId, Long voucherId, int memberLevel) {
        RateLimitService rateLimitService = rateLimitServiceProvider.getIfAvailable();
        if (rateLimitService == null) {
            return;
        }
        RateLimitDecision userDecision = rateLimitService.evaluate(RateLimitContext.builder()
                .scene("seckill_order")
                .dimension(RateLimitDimension.USER)
                .subjectKey(String.valueOf(userId))
                .algorithm(RateLimitAlgorithm.SLIDING_WINDOW)
                .limit(10)
                .windowSeconds(60)
                .memberLevel(memberLevel)
                .userId(userId)
                .activityId(voucherId)
                .build());
        if (!userDecision.isAllowed()) {
            recordSeckillMetric("rate_limited");
            throw new BaseException(userDecision.isBlacklisted()
                    ? BaseCode.RATE_LIMIT_BLACKLISTED
                    : BaseCode.RATE_LIMIT_EXCEEDED);
        }

        RateLimitDecision activityDecision = rateLimitService.evaluate(RateLimitContext.builder()
                .scene("seckill_order")
                .dimension(RateLimitDimension.ACTIVITY)
                .subjectKey(String.valueOf(voucherId))
                .algorithm(RateLimitAlgorithm.TOKEN_BUCKET)
                .limit(500)
                .windowSeconds(10)
                .burstCapacity(500)
                .refillRatePerSecond(200.0)
                .activityId(voucherId)
                .build());
        if (!activityDecision.isAllowed()) {
            recordSeckillMetric("rate_limited");
            throw new BaseException(BaseCode.RATE_LIMIT_EXCEEDED);
        }
    }

    private String resolveSafeTraceId(String rawTraceId) {
        if (rawTraceId == null || rawTraceId.isBlank()) {
            return "sw-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        }
        String trimmed = rawTraceId.trim();
        if (!SAFE_TRACE_ID_PATTERN.matcher(trimmed).matches()) {
            throw new BaseException(BaseCode.PARAMETER_ERROR, "traceId 仅允许 1-64 位字母、数字、下划线或连字符");
        }
        return trimmed;
    }

    private void verifyVoucherWindowPreCheck(SeckillVoucherCacheValue meta) {
        if (meta == null) {
            throw new BaseException(BaseCode.VOUCHER_NOT_EXIST);
        }
        if (meta.getStatus() != null && meta.getStatus() != 1) {
            throw new BaseException(BaseCode.VOUCHER_OFF_SHELF);
        }
        LocalDateTime now = LocalDateTime.now();
        if (meta.getBeginTime() != null && now.isBefore(meta.getBeginTime())) {
            throw new BaseException(BaseCode.SECKILL_NOT_STARTED);
        }
        if (meta.getEndTime() != null && now.isAfter(meta.getEndTime())) {
            throw new BaseException(BaseCode.SECKILL_ALREADY_ENDED);
        }
    }

    private SeckillVoucherCacheValue reloadVoucherStockSingleFlight(Long voucherId) {
        ServiceLockTool lockTool = serviceLockToolProvider == null ? null : serviceLockToolProvider.getIfAvailable();
        if (lockTool != null) {
            return lockTool.execute(LockType.REENTRANT, LockConstants.VOUCHER_STOCK_UPDATE,
                    new String[]{"warmup:" + voucherId}, () -> loadDbAndWarmVoucher(voucherId));
        }
        return loadDbAndWarmVoucher(voucherId);
    }

    private SeckillVoucherCacheValue loadDbAndWarmVoucher(Long voucherId) {
        Voucher dbVoucher = voucherMapper.selectById(voucherId);
        SeckillVoucher dbSv = seckillVoucherMapper.selectById(voucherId);
        if (dbVoucher == null || dbSv == null) {
            throw new BaseException(BaseCode.VOUCHER_NOT_EXIST);
        }
        return seckillVoucherService.warmSeckillVoucher(dbVoucher, dbSv, false);
    }

    private String resolveCallbackSecret() {
        String secret = orderTimeoutProperties == null
                ? DEFAULT_CALLBACK_SECRET
                : orderTimeoutProperties.getPaymentCallbackSecret();
        boolean strict = orderTimeoutProperties != null && orderTimeoutProperties.isStrictSecretValidation();
        if (strict && (secret == null || secret.isBlank() || DEFAULT_CALLBACK_SECRET.equals(secret))) {
            throw new BaseException(BaseCode.SYSTEM_ERROR, "生产环境必须配置独立的 SPOTWAVE_PAY_CALLBACK_SECRET");
        }
        return secret == null ? "" : secret;
    }

    private void runAfterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }

    private void recordSeckillMetric(String result) {
        if (spotWaveMetrics != null) {
            spotWaveMetrics.recordSeckillRequest(result);
        }
    }

    private void savePollingStatus(Long userId, Long orderId, Long voucherId, String state,
                                   Integer orderStatus, String message, boolean confirmed) {
        if (orderId == null) {
            return;
        }
        OrderStatusVo statusVo = OrderStatusVo.builder()
                .orderId(orderId)
                .voucherId(voucherId)
                .state(state)
                .orderStatus(orderStatus)
                .message(message)
                .confirmed(confirmed)
                .build();
        redisCache.setJson(
                RedisKeyBuild.createRedisKey(RedisKeyManage.SECKILL_ORDER_STATUS, userId + ":" + orderId),
                statusVo,
                24L,
                TimeUnit.HOURS
        );
    }

    private VoucherOrderVo toOrderVo(VoucherOrder order) {
        Voucher voucher = voucherMapper.selectById(order.getVoucherId());
        OrderStatus os = OrderStatus.fromCode(order.getStatus());
        ReconciliationStatus rs = ReconciliationStatus.fromCode(order.getReconciliationStatus());
        return VoucherOrderVo.builder()
                .id(order.getId())
                .userId(order.getUserId())
                .voucherId(order.getVoucherId())
                .shopId(voucher == null ? null : voucher.getShopId())
                .voucherTitle(voucher == null ? ("优惠券#" + order.getVoucherId()) : voucher.getTitle())
                .payValue(voucher == null ? 0L : voucher.getPayValue())
                .payType(order.getPayType())
                .status(order.getStatus())
                .statusDesc(os == null ? "" : os.getDesc())
                .reconciliationStatus(order.getReconciliationStatus())
                .reconciliationStatusDesc(rs == null ? "" : rs.getDesc())
                .createTime(order.getCreateTime())
                .payTime(order.getPayTime())
                .updateTime(order.getUpdateTime())
                .build();
    }

    private long parseLuaLong(List<Object> list, int index, long fallback) {
        if (list == null || list.size() <= index || list.get(index) == null) {
            return fallback;
        }
        Object v = list.get(index);
        if (v instanceof Number num) {
            return num.longValue();
        }
        return Long.parseLong(String.valueOf(v));
    }
}
