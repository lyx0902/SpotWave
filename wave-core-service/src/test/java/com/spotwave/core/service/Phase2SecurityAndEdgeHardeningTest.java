package com.spotwave.core.service;

import cn.hutool.crypto.digest.DigestUtil;
import com.spotwave.common.enums.BaseCode;
import com.spotwave.common.exception.BaseException;
import com.spotwave.core.cache.SeckillVoucherLocalCache;
import com.spotwave.core.canal.CanalBinlogConsumer;
import com.spotwave.core.canal.CanalBinlogMessage;
import com.spotwave.core.canal.CanalSyncProperties;
import com.spotwave.core.config.SpotWaveAuthProperties;
import com.spotwave.core.context.UserHolder;
import com.spotwave.core.controller.SearchController;
import com.spotwave.core.controller.ShopController;
import com.spotwave.core.controller.UploadController;
import com.spotwave.core.entity.Shop;
import com.spotwave.core.entity.User;
import com.spotwave.core.interceptor.LoginInterceptor;
import com.spotwave.core.mapper.SeckillVoucherMapper;
import com.spotwave.core.mapper.ShopMapper;
import com.spotwave.core.mapper.SignMapper;
import com.spotwave.core.mapper.VoucherMapper;
import com.spotwave.core.mq.producer.CacheInvalidateProducer;
import com.spotwave.idgen.core.SnowflakeIdGenerator;
import com.spotwave.parameter.dto.UserDto;
import com.spotwave.redis.common.serializer.Fastjson2JsonRedisSerializer;
import com.spotwave.redis.core.RedisCache;
import com.spotwave.redis.ratelimit.aspect.WaveRateLimitAspect;
import com.spotwave.redisson.bloom.core.BloomFilterHandler;
import com.spotwave.redisson.bloom.core.BloomFilterRegistry;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.serializer.SerializationException;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.method.HandlerMethod;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Phase 2 security, RBAC, password, serializer, IP anti-spoofing, and Canal CDC regression tests.
 */
@SuppressWarnings("unchecked")
class Phase2SecurityAndEdgeHardeningTest {

    @AfterEach
    void cleanupContext() {
        UserHolder.removeUser();
    }

    @Test
    void rbacInterceptorShouldBlockRegularUsersAndAllowAdminOrMerchant() throws Exception {
        SpotWaveAuthProperties props = new SpotWaveAuthProperties();
        LoginInterceptor interceptor = new LoginInterceptor(props);

        HandlerMethod adminRebuild = new HandlerMethod(
                mock(SearchController.class),
                SearchController.class.getMethod("rebuildIndices")
        );
        HandlerMethod merchantSaveShop = new HandlerMethod(
                mock(ShopController.class),
                ShopController.class.getMethod("saveShop", Shop.class)
        );

        // Regular USER blocked from ADMIN endpoint with 403
        UserHolder.saveUser(UserDto.builder().id(1002L).role("USER").build());
        MockHttpServletResponse resp1 = new MockHttpServletResponse();
        assertFalse(interceptor.preHandle(new MockHttpServletRequest("POST", "/search/admin/rebuild"), resp1, adminRebuild));
        assertEquals(403, resp1.getStatus());

        // MERCHANT allowed on saveShop, blocked on ADMIN rebuild
        UserHolder.saveUser(UserDto.builder().id(1001L).role("MERCHANT").build());
        MockHttpServletResponse resp2 = new MockHttpServletResponse();
        assertTrue(interceptor.preHandle(new MockHttpServletRequest("POST", "/shop"), resp2, merchantSaveShop));
        MockHttpServletResponse resp3 = new MockHttpServletResponse();
        assertFalse(interceptor.preHandle(new MockHttpServletRequest("POST", "/search/admin/rebuild"), resp3, adminRebuild));
        assertEquals(403, resp3.getStatus());

        // ADMIN (1000L via bootstrap fallback) allowed on ADMIN rebuild
        UserHolder.saveUser(UserDto.builder().id(1000L).build());
        MockHttpServletResponse resp4 = new MockHttpServletResponse();
        assertTrue(interceptor.preHandle(new MockHttpServletRequest("POST", "/search/admin/rebuild"), resp4, adminRebuild));
    }

    @Test
    void userServiceShouldHideOtpByDefaultUseBcryptRejectPassTheHashAndValidateUvDate() {
        RedisCache redisCache = mock(RedisCache.class);
        when(redisCache.setIfAbsent(any(), anyString(), anyLong(), any())).thenReturn(true, false);
        when(redisCache.hasKey(any())).thenReturn(true);

        UserService userService = new UserService(
                redisCache,
                mock(UserPhoneService.class),
                mock(UserInfoService.class),
                mock(SignMapper.class),
                new SnowflakeIdGenerator(1L, 1L, 1704067200000L, 5L),
                mock(ObjectProvider.class)
        );

        // Default config hides plaintext OTP in HTTP response
        String msg = userService.sendCode("13800138000");
        assertNotEquals(6, msg.length());
        assertTrue(msg.contains("已发送"));

        // Second rapid call blocked by per-phone cooldown
        BaseException cooldownEx = assertThrows(BaseException.class, () -> userService.sendCode("13800138000"));
        assertEquals(BaseCode.RATE_LIMIT_EXCEEDED.getCode(), cooldownEx.getCode());

        // BCrypt hashing + rejection of raw hash pass-the-hash + legacy MD5 migration
        String bcryptHash = userService.encodePassword("Wave@2026");
        assertTrue(bcryptHash.startsWith("$2a$"));
        User bcryptUser = User.builder().id(1L).password(bcryptHash).build();
        assertTrue(userService.verifyAndUpgradePassword(bcryptUser, "Wave@2026"));
        assertFalse(userService.verifyAndUpgradePassword(bcryptUser, bcryptHash));

        String legacyMd5 = DigestUtil.md5Hex("123456");
        User legacyUser = User.builder().id(2L).password(legacyMd5).build();
        // Raw MD5 digest must NOT be accepted as password (pass-the-hash blocked!)
        assertFalse(userService.verifyAndUpgradePassword(legacyUser, legacyMd5));
        // Real plaintext password succeeds and upgrades hash to BCrypt
        assertTrue(userService.verifyAndUpgradePassword(legacyUser, "123456"));
        assertTrue(legacyUser.getPassword().startsWith("$2a$"));

        // Invalid UV date rejected
        assertThrows(BaseException.class, () -> userService.getDailyUv("20990101"));
        assertThrows(BaseException.class, () -> userService.getDailyUv("../evil"));
    }

    @Test
    void uploadControllerShouldVerifyMagicBytesAndEnforceOwnership() {
        MockMultipartFile fakeJpg = new MockMultipartFile(
                "file", "evil.jpg", "image/jpeg", "<script>alert(1)</script>".getBytes(StandardCharsets.UTF_8)
        );
        assertFalse(UploadController.matchesImageMagicBytes(fakeJpg, "jpg"));

        byte[] pngHeader = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};
        MockMultipartFile validPng = new MockMultipartFile("file", "ok.png", "image/png", pngHeader);
        assertTrue(UploadController.matchesImageMagicBytes(validPng, "png"));

        UploadController controller = new UploadController();
        ReflectionTestUtils.setField(controller, "uploadBaseDir", "./uploads");
        ReflectionTestUtils.setField(controller, "urlPrefix", "/uploads");

        UserHolder.saveUser(UserDto.builder().id(1002L).role("USER").build());
        BaseException foreignDel = assertThrows(BaseException.class,
                () -> controller.deleteBlogImage("/uploads/blogs/1000/secret.png"));
        assertEquals(BaseCode.FORBIDDEN.getCode(), foreignDel.getCode());

        BaseException rootDel = assertThrows(BaseException.class,
                () -> controller.deleteBlogImage("/uploads"));
        assertEquals(BaseCode.PARAMETER_ERROR.getCode(), rootDel.getCode());
    }

    @Test
    void fastjson2SerializerShouldAllowSpotWavePackageAndBlockUntrustedAutoType() {
        Fastjson2JsonRedisSerializer<Object> serializer = new Fastjson2JsonRedisSerializer<>(Object.class);
        UserDto user = UserDto.builder().id(1000L).nickName("Wave").level(8).role("ADMIN").build();
        byte[] bytes = serializer.serialize(user);
        Object restored = serializer.deserialize(bytes);
        assertNotNull(restored);
        assertTrue(restored instanceof UserDto);
        assertEquals("ADMIN", ((UserDto) restored).getRole());

        byte[] malicious = "{\"@type\":\"java.lang.ProcessBuilder\",\"command\":[\"calc\"]}"
                .getBytes(StandardCharsets.UTF_8);
        assertThrows(SerializationException.class, () -> serializer.deserialize(malicious));
    }

    @Test
    void rateLimitAspectShouldBlockSpoofedForwardedHeadersFromUntrustedPeers() {
        // Untrusted direct client forging X-Forwarded-For -> must ignore header and use remoteAddr
        MockHttpServletRequest direct = new MockHttpServletRequest("GET", "/test/rate-limit-probe");
        direct.setRemoteAddr("203.0.113.55");
        direct.addHeader("X-Forwarded-For", "1.2.3.4");
        assertEquals("203.0.113.55", WaveRateLimitAspect.resolveClientIp(direct));

        // Trusted private proxy (OpenResty container) forwarding client + spoofed left hop -> rightmost untrusted hop
        MockHttpServletRequest proxied = new MockHttpServletRequest("GET", "/test/rate-limit-probe");
        proxied.setRemoteAddr("172.18.0.5");
        proxied.addHeader("X-Forwarded-For", "1.1.1.1, 198.51.100.77");
        assertEquals("198.51.100.77", WaveRateLimitAspect.resolveClientIp(proxied));
    }

    @Test
    void canalConsumerShouldIgnoreBenignDdlSkipStockOnlyStormAndRegisterBloomFilter() {
        CanalSyncProperties props = new CanalSyncProperties();
        props.setEnabled(true);
        ShopService shopService = mock(ShopService.class);
        ShopMapper shopMapper = mock(ShopMapper.class);
        VoucherMapper voucherMapper = mock(VoucherMapper.class);
        SeckillVoucherMapper svMapper = mock(SeckillVoucherMapper.class);
        SeckillVoucherService svService = mock(SeckillVoucherService.class);
        SeckillVoucherLocalCache localCache = mock(SeckillVoucherLocalCache.class);
        CacheInvalidateProducer invalidateProducer = mock(CacheInvalidateProducer.class);
        RedisCache redisCache = mock(RedisCache.class);
        BloomFilterRegistry bloomRegistry = mock(BloomFilterRegistry.class);
        BloomFilterHandler shopBloom = mock(BloomFilterHandler.class);
        when(bloomRegistry.getOrCreate("shop")).thenReturn(shopBloom);

        CanalBinlogConsumer consumer = new CanalBinlogConsumer(
                props, shopService, shopMapper, voucherMapper, svMapper,
                svService, localCache, invalidateProducer, redisCache
        );
        consumer.setBloomFilterRegistry(bloomRegistry);

        // 1. Benign DDL with null table must ACK cleanly without throwing to DLQ
        Acknowledgment ack = mock(Acknowledgment.class);
        ConsumerRecord<String, String> ddlRecord = new ConsumerRecord<>(
                "spotwave-canal-binlog", 0, 1L, null,
                "{\"isDdl\":true,\"type\":\"ALTER\",\"sql\":\"ALTER TABLE tb_shop COMMENT 'ok'\"}"
        );
        consumer.onBinlogRecord(ddlRecord, ack);
        verify(ack).acknowledge();

        // 2. Stock-only seckill voucher UPDATE must NOT trigger L1/Kafka invalidation storm
        CanalBinlogMessage stockOnly = CanalBinlogMessage.builder()
                .database("wave_1").table("tb_seckill_voucher_0").type("UPDATE").isDdl(false)
                .data(List.of(Map.of("voucher_id", "2001", "stock", "99")))
                .old(List.of(Map.of("stock", "100", "update_time", "2026-12-29 09:00:00")))
                .build();
        assertEquals(0, consumer.processBinlogMessage(stockOnly));
        verify(localCache, never()).evict(2001L);
        verify(invalidateProducer, never()).broadcastSync(eq(2001L), any(), anyString(), anyLong());

        // 3. New shop INSERT via Canal must register shopId into BloomFilter & GEO index
        when(shopMapper.selectById(99L)).thenReturn(
                Shop.builder().id(99L).name("新店").typeId(2L).x(121.45).y(31.22).build()
        );
        CanalBinlogMessage shopInsert = CanalBinlogMessage.builder()
                .database("wave_0").table("tb_shop").type("INSERT").isDdl(false)
                .data(List.of(Map.of("id", "99", "name", "新店")))
                .build();
        assertEquals(1, consumer.processBinlogMessage(shopInsert));
        verify(shopBloom).add("99");
        verify(redisCache, org.mockito.Mockito.times(2)).geoAdd(any(), eq(new Point(121.45, 31.22)), eq("99"));
    }
}
