package com.spotwave.core.ai;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.spotwave.ai.model.BlogVectorDocument;
import com.spotwave.ai.spi.SpotWaveAiDataProvider;
import com.spotwave.common.enums.VoucherStatus;
import com.spotwave.common.util.DateUtils;
import com.spotwave.core.entity.Blog;
import com.spotwave.core.entity.SeckillVoucher;
import com.spotwave.core.entity.Shop;
import com.spotwave.core.entity.Voucher;
import com.spotwave.core.mapper.BlogMapper;
import com.spotwave.core.mapper.SeckillVoucherMapper;
import com.spotwave.core.mapper.ShopMapper;
import com.spotwave.core.mapper.VoucherMapper;
import com.spotwave.core.search.SpotWaveSearchService;
import com.spotwave.core.service.AutoIssueVoucherService;
import com.spotwave.core.service.VoucherOrderService;
import com.spotwave.parameter.dto.HybridSearchDto;
import com.spotwave.parameter.dto.OrderQueryDto;
import com.spotwave.parameter.vo.ShopSearchResultVo;
import com.spotwave.parameter.vo.VoucherOrderVo;
import com.spotwave.parameter.vo.VoucherSubscribeStatusVo;
import com.spotwave.redis.core.RedisCache;
import com.spotwave.redis.core.RedisKeyBuild;
import com.spotwave.redis.core.RedisKeyManage;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Core-service implementation of {@link SpotWaveAiDataProvider} bridging live search,
 * seckill vouchers, personal orders/subscriptions, and discovery blogs into {@code wave-ai} (U6).
 */
@Service
@RequiredArgsConstructor
public class SpotWaveAiDataProviderImpl implements SpotWaveAiDataProvider {

    private final SpotWaveSearchService spotWaveSearchService;
    private final ShopMapper shopMapper;
    private final VoucherMapper voucherMapper;
    private final SeckillVoucherMapper seckillVoucherMapper;
    private final BlogMapper blogMapper;
    private final VoucherOrderService voucherOrderService;
    private final AutoIssueVoucherService autoIssueVoucherService;
    private final RedisCache redisCache;

    @Override
    public List<Map<String, Object>> searchNearbyTopShops(String keyword, Long typeId, Long maxAvgPriceFen,
                                                          Double x, Double y, int limit) {
        int safeLimit = Math.min(Math.max(limit, 1), 10);
        HybridSearchDto dto = HybridSearchDto.builder()
                .keyword(keyword)
                .typeId(typeId)
                .maxAvgPrice(maxAvgPriceFen)
                .x(x)
                .y(y)
                .radiusKm((x != null && y != null) ? 10.0 : null)
                .pageNum(1)
                .pageSize(safeLimit)
                .build();
        List<ShopSearchResultVo> shops = spotWaveSearchService.searchShops(dto);
        // If a tight 10km radius returns no matches (e.g. out-of-city coordinates), relax radius while preserving distance ranking.
        if ((shops == null || shops.isEmpty()) && x != null && y != null) {
            dto.setRadiusKm(null);
            shops = spotWaveSearchService.searchShops(dto);
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for (ShopSearchResultVo s : shops) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", s.getId());
            item.put("name", s.getName());
            item.put("typeId", s.getTypeId());
            item.put("area", s.getArea());
            item.put("address", s.getAddress());
            item.put("avgPrice", s.getAvgPrice());
            item.put("score", s.getScore());
            item.put("sold", s.getSold());
            item.put("distanceKm", s.getDistanceKm());
            item.put("detailPath", "/shopDetail/" + s.getId());
            rows.add(item);
        }
        return rows;
    }

    @Override
    public List<Map<String, Object>> queryAvailableSeckillVouchers(Long shopId, Long maxPayValueFen,
                                                                   Integer memberLevel) {
        LambdaQueryWrapper<Voucher> wrapper = new LambdaQueryWrapper<Voucher>()
                .eq(Voucher::getType, 1)
                .eq(Voucher::getStatus, VoucherStatus.ON_SHELF.getCode());
        if (shopId != null) {
            wrapper.eq(Voucher::getShopId, shopId);
        }
        if (maxPayValueFen != null && maxPayValueFen > 0) {
            wrapper.le(Voucher::getPayValue, maxPayValueFen);
        }

        List<Voucher> vouchers = voucherMapper.selectList(wrapper);
        LocalDateTime now = DateUtils.now();
        int userLvl = memberLevel == null ? 0 : memberLevel;
        List<Map<String, Object>> result = new ArrayList<>();

        for (Voucher v : vouchers) {
            SeckillVoucher sv = seckillVoucherMapper.selectById(v.getId());
            if (sv == null) {
                continue;
            }
            if (sv.getEndTime() != null && sv.getEndTime().isBefore(now)) {
                continue;
            }
            if (sv.getMinLevel() != null && userLvl < sv.getMinLevel()) {
                continue;
            }
            int liveStock = resolveLiveStock(v.getId(), sv);
            if (liveStock <= 0) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("voucherId", v.getId());
            item.put("shopId", v.getShopId());
            item.put("title", v.getTitle());
            item.put("subTitle", v.getSubTitle());
            item.put("payValue", v.getPayValue());
            item.put("actualValue", v.getActualValue());
            item.put("stock", liveStock);
            item.put("minLevel", sv.getMinLevel());
            item.put("beginTime", DateUtils.formatDateTime(sv.getBeginTime()));
            item.put("endTime", DateUtils.formatDateTime(sv.getEndTime()));
            item.put("detailPath", "/shopDetail/" + v.getShopId());
            result.add(item);
        }
        result.sort(Comparator.comparingInt(m -> -((Integer) m.get("stock"))));
        return result.size() > 10 ? result.subList(0, 10) : result;
    }

    @Override
    public Map<String, Object> queryUserOrdersAndSubscriptions(Long userId) {
        Map<String, Object> data = new LinkedHashMap<>();
        if (userId == null) {
            data.put("authenticated", false);
            data.put("orders", List.of());
            data.put("subscriptions", List.of());
            return data;
        }
        List<VoucherOrderVo> orders = voucherOrderService.queryOrders(OrderQueryDto.builder()
                .userId(userId)
                .pageNum(1)
                .pageSize(10)
                .build());
        List<VoucherSubscribeStatusVo> subscriptions = autoIssueVoucherService.listUserSubscriptions(userId);
        data.put("authenticated", true);
        // Only pass public voucher references and status to the external model.
        // Never serialize raw order records, user identifiers or payment details.
        data.put("orders", orders == null ? List.of() : orders.stream()
                .filter(order -> order != null && userId.equals(order.getUserId()) && order.getVoucherId() != null)
                .map(order -> Map.of("voucherId", order.getVoucherId(),
                        "statusDesc", order.getStatusDesc() == null ? "未知状态" : order.getStatusDesc()))
                .toList());
        data.put("subscriptions", subscriptions == null ? List.of() : subscriptions.stream()
                .filter(sub -> sub != null && userId.equals(sub.getUserId())
                        && Boolean.TRUE.equals(sub.getSubscribed()) && sub.getVoucherId() != null)
                .map(sub -> Map.of("voucherId", sub.getVoucherId(),
                        "statusDesc", sub.getStatusDesc() == null ? "已订阅" : sub.getStatusDesc()))
                .toList());
        return data;
    }

    @Override
    public List<BlogVectorDocument> loadQualityBlogsForRag() {
        List<Blog> blogs = blogMapper.selectList(null);
        if (blogs == null || blogs.isEmpty()) {
            return List.of();
        }
        Map<Long, Shop> shopCache = new HashMap<>();
        return blogs.stream()
                .filter(b -> b.getTitle() != null && !b.getTitle().isBlank()
                        && b.getContent() != null && !b.getContent().isBlank())
                .sorted(Comparator.comparingInt((Blog b) -> b.getLiked() == null ? 0 : b.getLiked()).reversed())
                .limit(200)
                .map(b -> {
                    Shop shop = b.getShopId() == null ? null
                            : shopCache.computeIfAbsent(b.getShopId(), shopMapper::selectById);
                    return BlogVectorDocument.builder()
                            .blogId(b.getId())
                            .shopId(b.getShopId())
                            .shopName(shop == null ? "SpotWave精选商户" : shop.getName())
                            .area(shop == null ? "" : shop.getArea())
                            .avgPrice(shop == null ? null : shop.getAvgPrice())
                            .score(shop == null ? 45 : shop.getScore())
                            .liked(b.getLiked() == null ? 0 : b.getLiked())
                            .title(b.getTitle())
                            .content(b.getContent())
                            .build();
                })
                .toList();
    }

    private int resolveLiveStock(Long voucherId, SeckillVoucher sv) {
        if (redisCache != null) {
            try {
                String cached = redisCache.get(RedisKeyBuild.createRedisKey(RedisKeyManage.SECKILL_STOCK, voucherId));
                if (cached != null && !cached.isBlank()) {
                    return Integer.parseInt(cached);
                }
            } catch (Exception ignored) {
                // Fall back to DB stock
            }
        }
        return sv.getStock() == null ? 0 : sv.getStock();
    }
}
