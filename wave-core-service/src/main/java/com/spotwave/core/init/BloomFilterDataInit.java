package com.spotwave.core.init;

import com.spotwave.core.entity.Shop;
import com.spotwave.core.entity.User;
import com.spotwave.core.entity.Voucher;
import com.spotwave.core.mapper.ShopMapper;
import com.spotwave.core.mapper.UserMapper;
import com.spotwave.core.mapper.VoucherMapper;
import com.spotwave.redisson.bloom.core.BloomFilterHandler;
import com.spotwave.redisson.bloom.core.BloomFilterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Startup initializer preheating shop, voucher, and user Bloom filters to prevent cache penetration.
 */
@Slf4j
@Order(10)
@Component
@RequiredArgsConstructor
public class BloomFilterDataInit implements ApplicationRunner {

    private final ObjectProvider<BloomFilterRegistry> bloomFilterRegistryProvider;
    private final ShopMapper shopMapper;
    private final VoucherMapper voucherMapper;
    private final UserMapper userMapper;

    @Value("${spotwave.init.enabled:true}")
    private boolean initEnabled;

    @Override
    public void run(ApplicationArguments args) {
        if (!initEnabled) {
            return;
        }
        BloomFilterRegistry registry = bloomFilterRegistryProvider.getIfAvailable();
        if (registry == null) {
            return;
        }
        try {
            BloomFilterHandler shopFilter = registry.getOrCreate("shop");
            List<String> shopIds = shopMapper.selectList(null).stream().map(Shop::getId).map(String::valueOf).toList();
            shopFilter.addAll(shopIds);

            BloomFilterHandler voucherFilter = registry.getOrCreate("voucher");
            List<String> voucherIds = voucherMapper.selectList(null).stream().map(Voucher::getId).map(String::valueOf).toList();
            voucherFilter.addAll(voucherIds);

            BloomFilterHandler userFilter = registry.getOrCreate("user");
            List<String> userIds = userMapper.selectList(null).stream().map(User::getId).map(String::valueOf).toList();
            userFilter.addAll(userIds);

            log.info("SpotWave BloomFilterDataInit completed: shops={}, vouchers={}, users={}",
                    shopIds.size(), voucherIds.size(), userIds.size());
        } catch (Exception ex) {
            log.warn("BloomFilterDataInit skipped due to infrastructure unavailability: {}", ex.getMessage());
        }
    }
}
