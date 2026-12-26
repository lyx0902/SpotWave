package com.spotwave.core.service;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.spotwave.common.enums.BaseCode;
import com.spotwave.common.exception.BaseException;
import com.spotwave.core.cache.SeckillVoucherLocalCache;
import com.spotwave.core.context.UserHolder;
import com.spotwave.core.entity.SeckillVoucher;
import com.spotwave.core.entity.Voucher;
import com.spotwave.core.mapper.VoucherMapper;
import com.spotwave.core.mq.producer.CacheInvalidateProducer;
import com.spotwave.idgen.core.SnowflakeIdGenerator;
import com.spotwave.parameter.dto.SeckillVoucherAddDto;
import com.spotwave.parameter.dto.VoucherAddDto;
import com.spotwave.parameter.dto.VoucherUpdateDto;
import com.spotwave.parameter.vo.VoucherSubscribeStatusVo;
import com.spotwave.parameter.vo.VoucherVo;
import com.spotwave.redis.core.RedisCache;
import com.spotwave.redis.core.RedisKeyBuild;
import com.spotwave.redis.core.RedisKeyManage;
import com.spotwave.redisson.bloom.core.BloomFilterRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Voucher management service supporting standard & seckill voucher publishing, modification, and storefront queries.
 */
@Service
@RequiredArgsConstructor
public class VoucherService extends ServiceImpl<VoucherMapper, Voucher> {

    private final SnowflakeIdGenerator snowflakeIdGenerator;
    private final SeckillVoucherService seckillVoucherService;
    private final AutoIssueVoucherService autoIssueVoucherService;
    private final SeckillVoucherLocalCache localCache;
    private final CacheInvalidateProducer cacheInvalidateProducer;
    private final RedisCache redisCache;
    private final ObjectProvider<BloomFilterRegistry> bloomFilterRegistryProvider;

    @Transactional(rollbackFor = Exception.class)
    public Long addRegularVoucher(VoucherAddDto dto) {
        long voucherId = snowflakeIdGenerator.nextId();
        Voucher voucher = Voucher.builder()
                .id(voucherId)
                .shopId(dto.getShopId())
                .title(dto.getTitle())
                .subTitle(dto.getSubTitle() == null ? "" : dto.getSubTitle())
                .rules(dto.getRules() == null ? "" : dto.getRules())
                .payValue(dto.getPayValue())
                .actualValue(dto.getActualValue())
                .type(0)
                .status(dto.getStatus() == null ? 1 : dto.getStatus())
                .createTime(LocalDateTime.now())
                .updateTime(LocalDateTime.now())
                .build();
        save(voucher);
        registerInBloomFilter(voucherId);
        return voucherId;
    }

    @Transactional(rollbackFor = Exception.class)
    public Long addSeckillVoucher(SeckillVoucherAddDto dto) {
        if (dto.getEndTime().isBefore(dto.getBeginTime())) {
            throw new BaseException(BaseCode.PARAMETER_ERROR, "秒杀结束时间不能早于开始时间");
        }
        long voucherId = snowflakeIdGenerator.nextId();
        LocalDateTime now = LocalDateTime.now();

        Voucher voucher = Voucher.builder()
                .id(voucherId)
                .shopId(dto.getShopId())
                .title(dto.getTitle())
                .subTitle(dto.getSubTitle() == null ? "" : dto.getSubTitle())
                .rules(dto.getRules() == null ? "" : dto.getRules())
                .payValue(dto.getPayValue())
                .actualValue(dto.getActualValue())
                .type(1)
                .status(dto.getStatus() == null ? 1 : dto.getStatus())
                .createTime(now)
                .updateTime(now)
                .build();
        save(voucher);

        SeckillVoucher seckillVoucher = SeckillVoucher.builder()
                .voucherId(voucherId)
                .stock(dto.getStock())
                .initStock(dto.getStock())
                .allowedLevels(dto.getAllowedLevels() == null ? "" : dto.getAllowedLevels())
                .minLevel(dto.getMinLevel() == null ? 0 : dto.getMinLevel())
                .beginTime(dto.getBeginTime())
                .endTime(dto.getEndTime())
                .createTime(now)
                .updateTime(now)
                .build();
        seckillVoucherService.save(seckillVoucher);

        registerInBloomFilter(voucherId);
        seckillVoucherService.warmSeckillVoucher(voucher, seckillVoucher, true);
        autoIssueVoucherService.schedulePreSaleReminder(voucher, seckillVoucher, List.of());
        return voucherId;
    }

    @Transactional(rollbackFor = Exception.class)
    public VoucherVo updateVoucher(VoucherUpdateDto dto, Long operatorId) {
        Voucher voucher = getById(dto.getVoucherId());
        if (voucher == null) {
            throw new BaseException(BaseCode.VOUCHER_NOT_EXIST);
        }
        if (dto.getTitle() != null) {
            voucher.setTitle(dto.getTitle());
        }
        if (dto.getSubTitle() != null) {
            voucher.setSubTitle(dto.getSubTitle());
        }
        if (dto.getRules() != null) {
            voucher.setRules(dto.getRules());
        }
        if (dto.getPayValue() != null) {
            voucher.setPayValue(dto.getPayValue());
        }
        if (dto.getActualValue() != null) {
            voucher.setActualValue(dto.getActualValue());
        }
        if (dto.getStatus() != null) {
            voucher.setStatus(dto.getStatus());
        }
        voucher.setUpdateTime(LocalDateTime.now());
        updateById(voucher);

        if (Integer.valueOf(1).equals(voucher.getType())) {
            SeckillVoucher sv = seckillVoucherService.getById(voucher.getId());
            if (sv != null) {
                if (dto.getBeginTime() != null) {
                    sv.setBeginTime(dto.getBeginTime());
                }
                if (dto.getEndTime() != null) {
                    sv.setEndTime(dto.getEndTime());
                }
                if (dto.getAllowedLevels() != null) {
                    sv.setAllowedLevels(dto.getAllowedLevels());
                }
                if (dto.getMinLevel() != null) {
                    sv.setMinLevel(dto.getMinLevel());
                }
                sv.setUpdateTime(LocalDateTime.now());
                seckillVoucherService.updateById(sv);
                seckillVoucherService.warmSeckillVoucher(voucher, sv, false);
            }
        }

        localCache.evict(voucher.getId());
        redisCache.delete(RedisKeyBuild.createRedisKey(RedisKeyManage.SECKILL_VOUCHER_META, voucher.getId()));
        cacheInvalidateProducer.broadcastVoucherEvict(voucher.getId(), voucher.getShopId(), "VOUCHER_UPDATE", operatorId);
        return queryVoucherDetail(voucher.getId());
    }

    public List<VoucherVo> queryVoucherOfShop(Long shopId) {
        List<Voucher> vouchers = lambdaQuery()
                .eq(Voucher::getShopId, shopId)
                .orderByDesc(Voucher::getType)
                .orderByDesc(Voucher::getCreateTime)
                .list();
        Long currentUserId = UserHolder.getUserId();
        List<VoucherVo> result = new ArrayList<>(vouchers.size());
        for (Voucher voucher : vouchers) {
            result.add(toVoucherVo(voucher, currentUserId));
        }
        return result;
    }

    public VoucherVo queryVoucherDetail(Long voucherId) {
        Voucher voucher = getById(voucherId);
        if (voucher == null) {
            throw new BaseException(BaseCode.VOUCHER_NOT_EXIST);
        }
        return toVoucherVo(voucher, UserHolder.getUserId());
    }

    private VoucherVo toVoucherVo(Voucher voucher, Long currentUserId) {
        VoucherVo.VoucherVoBuilder builder = VoucherVo.builder()
                .id(voucher.getId())
                .shopId(voucher.getShopId())
                .title(voucher.getTitle())
                .subTitle(voucher.getSubTitle())
                .rules(voucher.getRules())
                .payValue(voucher.getPayValue())
                .actualValue(voucher.getActualValue())
                .type(voucher.getType())
                .status(voucher.getStatus())
                .subscribed(Boolean.FALSE)
                .subscriberCount(0L);

        if (Integer.valueOf(1).equals(voucher.getType())) {
            SeckillVoucher sv = seckillVoucherService.getById(voucher.getId());
            if (sv != null) {
                int liveStock = seckillVoucherService.resolveLiveStock(voucher.getId(), sv.getStock());
                VoucherSubscribeStatusVo subStatus = autoIssueVoucherService.getSubscribeStatus(currentUserId, voucher.getId());
                builder.stock(liveStock)
                        .initStock(sv.getInitStock())
                        .beginTime(sv.getBeginTime())
                        .endTime(sv.getEndTime())
                        .allowedLevels(sv.getAllowedLevels())
                        .minLevel(sv.getMinLevel())
                        .subscribed(subStatus.getSubscribed())
                        .subscriberCount(subStatus.getSubscriberCount());
            }
        }
        return builder.build();
    }

    private void registerInBloomFilter(Long voucherId) {
        BloomFilterRegistry registry = bloomFilterRegistryProvider.getIfAvailable();
        if (registry != null) {
            registry.getOrCreate("voucher").add(String.valueOf(voucherId));
        }
    }
}
