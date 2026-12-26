package com.spotwave.core.init;

import com.spotwave.common.enums.VoucherStatus;
import com.spotwave.common.util.DateUtils;
import com.spotwave.core.entity.SeckillVoucher;
import com.spotwave.core.entity.Voucher;
import com.spotwave.core.mapper.SeckillVoucherMapper;
import com.spotwave.core.mapper.VoucherMapper;
import com.spotwave.core.service.SeckillVoucherService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Startup initializer and periodic hotspot renewal job warming active seckill vouchers into Redis and Caffeine.
 */
@Slf4j
@Order(30)
@Component
@RequiredArgsConstructor
public class SeckillHotVoucherWarmupInit implements ApplicationRunner {

    private final VoucherMapper voucherMapper;
    private final SeckillVoucherMapper seckillVoucherMapper;
    private final SeckillVoucherService seckillVoucherService;

    @Value("${spotwave.init.enabled:true}")
    private boolean initEnabled;

    @Override
    public void run(ApplicationArguments args) {
        if (!initEnabled) {
            return;
        }
        warmActiveSeckillVouchers(false);
    }

    @Scheduled(fixedDelay = 300_000L, initialDelay = 300_000L)
    public void renewHotspotVoucherCaches() {
        if (!initEnabled) {
            return;
        }
        warmActiveSeckillVouchers(false);
    }

    public int warmActiveSeckillVouchers(boolean forceOverwriteStock) {
        try {
            LocalDateTime now = DateUtils.now();
            List<SeckillVoucher> allSeckill = seckillVoucherMapper.selectList(null);
            int warmed = 0;
            for (SeckillVoucher sv : allSeckill) {
                if (sv.getEndTime() != null && sv.getEndTime().isBefore(now)) {
                    continue;
                }
                Voucher voucher = voucherMapper.selectById(sv.getVoucherId());
                if (voucher == null || !VoucherStatus.ON_SHELF.getCode().equals(voucher.getStatus())) {
                    continue;
                }
                seckillVoucherService.warmSeckillVoucher(voucher, sv, forceOverwriteStock);
                warmed++;
            }
            log.info("SpotWave SeckillHotVoucherWarmupInit warmed {} active seckill vouchers", warmed);
            return warmed;
        } catch (Exception ex) {
            log.warn("SeckillHotVoucherWarmupInit skipped due to infrastructure unavailability: {}", ex.getMessage());
            return 0;
        }
    }
}
