package com.spotwave.core.service;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.spotwave.common.constant.LockConstants;
import com.spotwave.common.enums.BaseCode;
import com.spotwave.common.enums.BusinessType;
import com.spotwave.common.enums.LogType;
import com.spotwave.common.enums.ReconciliationStatus;
import com.spotwave.common.enums.StockUpdateType;
import com.spotwave.common.exception.BaseException;
import com.spotwave.common.util.DateUtils;
import com.spotwave.core.cache.SeckillVoucherCacheValue;
import com.spotwave.core.cache.SeckillVoucherLocalCache;
import com.spotwave.core.entity.SeckillVoucher;
import com.spotwave.core.entity.Voucher;
import com.spotwave.core.mapper.SeckillVoucherMapper;
import com.spotwave.core.mapper.VoucherMapper;
import com.spotwave.core.mq.producer.CacheInvalidateProducer;
import com.spotwave.core.observability.SpotWaveMetrics;
import com.spotwave.parameter.dto.VoucherStockUpdateDto;
import com.spotwave.redis.core.RedisCache;
import com.spotwave.redis.core.RedisKeyBuild;
import com.spotwave.redis.core.RedisKeyManage;
import com.spotwave.redis.ratelimit.core.SeckillAccessTokenService;
import com.spotwave.redisson.common.enums.LockType;
import com.spotwave.redisson.lock.core.ServiceLockTool;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Seckill voucher metadata, member-tier eligibility, stock adjustment, and multi-level cache warm-up service.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SeckillVoucherService extends ServiceImpl<SeckillVoucherMapper, SeckillVoucher> {

    private final VoucherMapper voucherMapper;
    private final RedisCache redisCache;
    private final SeckillVoucherLocalCache localCache;
    private final CacheInvalidateProducer cacheInvalidateProducer;
    private final VoucherReconcileLogService reconcileLogService;
    private final AutoIssueVoucherService autoIssueVoucherService;
    private final ObjectProvider<SeckillAccessTokenService> accessTokenServiceProvider;
    private final ObjectProvider<ServiceLockTool> serviceLockToolProvider;
    private SpotWaveMetrics spotWaveMetrics;

    @Autowired(required = false)
    public void setSpotWaveMetrics(SpotWaveMetrics spotWaveMetrics) {
        this.spotWaveMetrics = spotWaveMetrics;
    }

    /**
     * Loads seckill voucher metadata through Caffeine -> Redis -> Sharded DB.
     */
    public SeckillVoucherCacheValue loadVoucherMeta(Long voucherId) {
        if (voucherId == null) {
            throw new BaseException(BaseCode.VOUCHER_NOT_EXIST);
        }
        SeckillVoucherCacheValue local = localCache.get(voucherId);
        if (local != null) {
            if (spotWaveMetrics != null) {
                spotWaveMetrics.recordCacheAccess("l1_caffeine");
            }
            return local;
        }
        RedisKeyBuild metaKey = RedisKeyBuild.createRedisKey(RedisKeyManage.SECKILL_VOUCHER_META, voucherId);
        SeckillVoucherCacheValue cached = redisCache.getJson(metaKey, SeckillVoucherCacheValue.class);
        if (cached != null) {
            if (spotWaveMetrics != null) {
                spotWaveMetrics.recordCacheAccess("l2_redis");
            }
            localCache.put(voucherId, cached);
            return cached;
        }
        if (spotWaveMetrics != null) {
            spotWaveMetrics.recordCacheAccess("db_fallback");
        }
        Voucher voucher = voucherMapper.selectById(voucherId);
        SeckillVoucher sv = getById(voucherId);
        if (voucher == null || sv == null) {
            throw new BaseException(BaseCode.VOUCHER_NOT_EXIST);
        }
        return warmSeckillVoucher(voucher, sv, false);
    }

    /**
     * Preheats voucher metadata, stock, and pre-auth access token quota into Redis and Caffeine.
     */
    public SeckillVoucherCacheValue warmSeckillVoucher(Voucher voucher, SeckillVoucher sv, boolean overwriteStock) {
        long ttlSeconds = DateUtils.secondsUntil(sv.getEndTime(), 600L) + 3600L;
        SeckillVoucherCacheValue meta = SeckillVoucherCacheValue.builder()
                .voucherId(voucher.getId())
                .shopId(voucher.getShopId())
                .title(voucher.getTitle())
                .payValue(voucher.getPayValue())
                .actualValue(voucher.getActualValue())
                .status(voucher.getStatus())
                .stock(sv.getStock())
                .initStock(sv.getInitStock())
                .allowedLevels(sv.getAllowedLevels())
                .minLevel(sv.getMinLevel() == null ? 0 : sv.getMinLevel())
                .beginTime(sv.getBeginTime())
                .endTime(sv.getEndTime())
                .build();

        RedisKeyBuild metaKey = RedisKeyBuild.createRedisKey(RedisKeyManage.SECKILL_VOUCHER_META, voucher.getId());
        redisCache.setJson(metaKey, meta, ttlSeconds, TimeUnit.SECONDS);

        RedisKeyBuild stockKey = RedisKeyBuild.createRedisKey(RedisKeyManage.SECKILL_STOCK, voucher.getId());
        if (overwriteStock) {
            redisCache.set(stockKey, String.valueOf(Math.max(0, sv.getStock())), ttlSeconds, TimeUnit.SECONDS);
        } else if (!Boolean.TRUE.equals(redisCache.setIfAbsent(stockKey,
                String.valueOf(Math.max(0, sv.getStock())), ttlSeconds, TimeUnit.SECONDS))) {
            redisCache.expire(stockKey, ttlSeconds, TimeUnit.SECONDS);
        }

        SeckillAccessTokenService tokenService = accessTokenServiceProvider.getIfAvailable();
        if (tokenService != null) {
            int accessQuota = Math.max(sv.getStock() * 3, 50);
            if (overwriteStock) {
                tokenService.initializeQuota(voucher.getId(), accessQuota, ttlSeconds);
            } else {
                redisCache.setIfAbsent(RedisKeyBuild.createRedisKey(RedisKeyManage.SECKILL_ACCESS_QUOTA, voucher.getId()),
                        String.valueOf(accessQuota), Math.max(60L, ttlSeconds), TimeUnit.SECONDS);
            }
        }

        localCache.put(voucher.getId(), meta);
        return meta;
    }

    /**
     * Verifies whether a user's member level (0-9) satisfies both {@code minLevel} and {@code allowedLevels}.
     */
    public void verifyMemberLevelEligibility(SeckillVoucherCacheValue meta, int userLevel) {
        if (meta == null) {
            throw new BaseException(BaseCode.VOUCHER_NOT_EXIST);
        }
        int minLevel = meta.getMinLevel() == null ? 0 : meta.getMinLevel();
        if (userLevel < minLevel) {
            throw new BaseException(BaseCode.USER_LEVEL_NOT_ELIGIBLE,
                    "需要 VIP" + minLevel + " 及以上会员等级方可参与本场秒杀");
        }
        String allowed = meta.getAllowedLevels();
        if (allowed != null && !allowed.isBlank()) {
            Set<Integer> allowedSet = Arrays.stream(allowed.split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .map(Integer::valueOf)
                    .collect(Collectors.toSet());
            if (!allowedSet.isEmpty() && !allowedSet.contains(userLevel)) {
                throw new BaseException(BaseCode.USER_LEVEL_NOT_ELIGIBLE,
                        "当前会员等级 VIP" + userLevel + " 不在允许参与等级列表[" + allowed + "]内");
            }
        }
    }

    /**
     * Adjusts seckill stock under distributed lock, records reconciliation log, broadcasts cache invalidation,
     * and wakes up sold-out restock subscribers whenever stock increases.
     */
    @Transactional(rollbackFor = Exception.class)
    public SeckillVoucher updateStock(VoucherStockUpdateDto dto, Long operatorId) {
        ServiceLockTool lockTool = serviceLockToolProvider.getIfAvailable();
        if (lockTool != null) {
            return lockTool.execute(LockType.WRITE, LockConstants.VOUCHER_STOCK_UPDATE,
                    new String[]{String.valueOf(dto.getVoucherId())}, () -> doUpdateStock(dto, operatorId));
        }
        return doUpdateStock(dto, operatorId);
    }

    private SeckillVoucher doUpdateStock(VoucherStockUpdateDto dto, Long operatorId) {
        StockUpdateType updateType = StockUpdateType.fromCode(dto.getUpdateType());
        if (updateType == null) {
            throw new BaseException(BaseCode.PARAMETER_ERROR, "不支持的库存变更类型");
        }
        Voucher voucher = voucherMapper.selectById(dto.getVoucherId());
        SeckillVoucher sv = getById(dto.getVoucherId());
        if (voucher == null || sv == null) {
            throw new BaseException(BaseCode.VOUCHER_NOT_EXIST);
        }

        int beforeQty = sv.getStock() == null ? 0 : sv.getStock();
        int afterQty;
        int changeQty;
        switch (updateType) {
            case INCREASE -> {
                changeQty = dto.getQuantity();
                afterQty = beforeQty + changeQty;
            }
            case DECREASE -> {
                if (dto.getQuantity() > beforeQty) {
                    throw new BaseException(BaseCode.SECKILL_STOCK_NOT_ENOUGH, "扣减数量超过当前剩余库存");
                }
                changeQty = -dto.getQuantity();
                afterQty = beforeQty - dto.getQuantity();
            }
            case RESET -> {
                afterQty = dto.getQuantity();
                changeQty = afterQty - beforeQty;
            }
            default -> throw new BaseException(BaseCode.PARAMETER_ERROR);
        }

        sv.setStock(afterQty);
        if (afterQty > (sv.getInitStock() == null ? 0 : sv.getInitStock())) {
            sv.setInitStock(afterQty);
        }
        sv.setUpdateTime(LocalDateTime.now());
        updateById(sv);

        warmSeckillVoucher(voucher, sv, true);
        cacheInvalidateProducer.broadcastVoucherEvict(voucher.getId(), voucher.getShopId(),
                "STOCK_" + updateType.name(), operatorId);

        reconcileLogService.recordLog(
                0L,
                operatorId == null ? 0L : operatorId,
                voucher.getId(),
                UUID.randomUUID().toString(),
                beforeQty,
                changeQty,
                afterQty,
                "stock-" + UUID.randomUUID().toString().substring(0, 8),
                LogType.RESTOCK,
                BusinessType.VOUCHER_RESTOCK,
                ReconciliationStatus.MATCHED,
                dto.getReason() == null ? updateType.getDesc() : dto.getReason()
        );

        if (changeQty > 0 && (beforeQty == 0 || afterQty > beforeQty)) {
            autoIssueVoucherService.notifySubscribersOnStockAvailable(voucher.getId(), changeQty, "MERCHANT_RESTOCK");
        }
        return sv;
    }

    public int resolveLiveStock(Long voucherId, Integer fallbackDbStock) {
        String cached = redisCache.get(RedisKeyBuild.createRedisKey(RedisKeyManage.SECKILL_STOCK, voucherId));
        if (cached != null && !cached.isBlank()) {
            try {
                return Integer.parseInt(cached);
            } catch (NumberFormatException ignored) {
                return fallbackDbStock == null ? 0 : fallbackDbStock;
            }
        }
        return fallbackDbStock == null ? 0 : fallbackDbStock;
    }
}
