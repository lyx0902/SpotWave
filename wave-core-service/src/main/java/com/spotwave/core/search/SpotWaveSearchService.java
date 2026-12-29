package com.spotwave.core.search;

import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.spotwave.core.entity.Blog;
import com.spotwave.core.entity.Shop;
import com.spotwave.core.mapper.BlogMapper;
import com.spotwave.core.mapper.ShopMapper;
import com.spotwave.parameter.dto.HybridSearchDto;
import com.spotwave.parameter.vo.BlogSearchResultVo;
import com.spotwave.parameter.vo.ShopSearchResultVo;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Hybrid merchant & discovery blog full-text + GEO search service backed by Elasticsearch 8
 * with automatic MySQL + Haversine graceful degradation (U5).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SpotWaveSearchService {

    private final SearchProperties properties;
    private final ElasticsearchRestClient esClient;
    private final ShopMapper shopMapper;
    private final BlogMapper blogMapper;
    private volatile boolean indicesInitialized;

    public boolean ensureIndicesInitialized() {
        if (!properties.isEnabled()) {
            return false;
        }
        if (indicesInitialized) {
            return true;
        }
        synchronized (this) {
            if (indicesInitialized) {
                return true;
            }
            boolean shopOk = esClient.ensureIndex(properties.getShopIndex(), loadResource("es/spotwave_shop_mapping.json"));
            boolean blogOk = esClient.ensureIndex(properties.getBlogIndex(), loadResource("es/spotwave_blog_mapping.json"));
            indicesInitialized = shopOk && blogOk;
            return indicesInitialized;
        }
    }

    public List<ShopSearchResultVo> searchShops(HybridSearchDto dto) {
        if (properties.isEnabled()) {
            String dsl = SearchQueryDslBuilder.buildShopSearchDsl(dto);
            JSONObject resp = esClient.search(properties.getShopIndex(), dsl);
            if (resp != null && resp.containsKey("hits")) {
                return parseShopHits(resp, dto);
            }
        }
        return fallbackSearchShops(dto);
    }

    public List<BlogSearchResultVo> searchBlogs(HybridSearchDto dto) {
        if (properties.isEnabled()) {
            String dsl = SearchQueryDslBuilder.buildBlogSearchDsl(dto);
            JSONObject resp = esClient.search(properties.getBlogIndex(), dsl);
            if (resp != null && resp.containsKey("hits")) {
                return parseBlogHits(resp, dto);
            }
        }
        return fallbackSearchBlogs(dto);
    }

    public boolean syncShopById(Long shopId) {
        if (!properties.isEnabled() || shopId == null) {
            return false;
        }
        ensureIndicesInitialized();
        Shop shop = shopMapper.selectById(shopId);
        if (shop == null) {
            return deleteShopDoc(shopId);
        }
        return esClient.upsertDocument(properties.getShopIndex(), String.valueOf(shopId), toShopDoc(shop));
    }

    public boolean deleteShopDoc(Long shopId) {
        return properties.isEnabled() && shopId != null
                && esClient.deleteDocument(properties.getShopIndex(), String.valueOf(shopId));
    }

    public boolean syncBlogById(Long blogId) {
        if (!properties.isEnabled() || blogId == null) {
            return false;
        }
        ensureIndicesInitialized();
        Blog blog = blogMapper.selectById(blogId);
        if (blog == null) {
            return deleteBlogDoc(blogId);
        }
        Shop shop = blog.getShopId() == null ? null : shopMapper.selectById(blog.getShopId());
        return esClient.upsertDocument(properties.getBlogIndex(), String.valueOf(blogId), toBlogDoc(blog, shop));
    }

    public boolean deleteBlogDoc(Long blogId) {
        return properties.isEnabled() && blogId != null
                && esClient.deleteDocument(properties.getBlogIndex(), String.valueOf(blogId));
    }

    /**
     * Rebuilds both shop and blog Elasticsearch indices cleanly (deleting any stale/dynamic mapping first).
     */
    public Map<String, Object> rebuildAllIndices() {
        Map<String, Object> summary = new LinkedHashMap<>();
        if (!properties.isEnabled()) {
            summary.put("enabled", false);
            summary.put("message", "spotwave.search.es.enabled=false, skipped ES rebuild");
            return summary;
        }
        String shopMapping = loadResource("es/spotwave_shop_mapping.json");
        String blogMapping = loadResource("es/spotwave_blog_mapping.json");
        esClient.deleteIndex(properties.getShopIndex());
        esClient.deleteIndex(properties.getBlogIndex());
        indicesInitialized = false;

        boolean shopIndexReady = esClient.ensureIndex(properties.getShopIndex(), shopMapping);
        boolean blogIndexReady = esClient.ensureIndex(properties.getBlogIndex(), blogMapping);
        indicesInitialized = shopIndexReady && blogIndexReady;

        List<Shop> shops = shopMapper.selectList(null);
        Map<Long, Shop> shopMap = new HashMap<>();
        Map<String, Map<String, Object>> shopDocs = new LinkedHashMap<>();
        for (Shop s : shops) {
            shopMap.put(s.getId(), s);
            shopDocs.put(String.valueOf(s.getId()), toShopDoc(s));
        }

        List<Blog> blogs = blogMapper.selectList(null);
        Map<String, Map<String, Object>> blogDocs = new LinkedHashMap<>();
        for (Blog b : blogs) {
            blogDocs.put(String.valueOf(b.getId()), toBlogDoc(b, shopMap.get(b.getShopId())));
        }

        boolean shopBulkOk = shopIndexReady && esClient.bulkUpsert(properties.getShopIndex(), shopDocs);
        boolean blogBulkOk = blogIndexReady && esClient.bulkUpsert(properties.getBlogIndex(), blogDocs);

        summary.put("enabled", true);
        summary.put("shopIndex", properties.getShopIndex());
        summary.put("shopsIndexed", shopBulkOk ? shopDocs.size() : 0);
        summary.put("blogIndex", properties.getBlogIndex());
        summary.put("blogsIndexed", blogBulkOk ? blogDocs.size() : 0);
        summary.put("success", shopBulkOk && blogBulkOk);
        return summary;
    }

    private List<ShopSearchResultVo> parseShopHits(JSONObject resp, HybridSearchDto dto) {
        JSONArray hits = resp.getJSONObject("hits").getJSONArray("hits");
        List<ShopSearchResultVo> results = new ArrayList<>();
        if (hits == null) {
            return results;
        }
        for (int i = 0; i < hits.size(); i++) {
            JSONObject hit = hits.getJSONObject(i);
            JSONObject src = hit.getJSONObject("_source");
            if (src == null) {
                continue;
            }
            Double dist = null;
            JSONObject loc = src.getJSONObject("location");
            if (dto.getX() != null && dto.getY() != null && loc != null) {
                dist = haversineKm(dto.getY(), dto.getX(), loc.getDoubleValue("lat"), loc.getDoubleValue("lon"));
            }
            results.add(ShopSearchResultVo.builder()
                    .id(src.getLong("id"))
                    .name(src.getString("name"))
                    .typeId(src.getLong("typeId"))
                    .images(src.getString("images"))
                    .area(src.getString("area"))
                    .address(src.getString("address"))
                    .avgPrice(src.getLong("avgPrice"))
                    .sold(src.getInteger("sold"))
                    .comments(src.getInteger("comments"))
                    .score(src.getInteger("score"))
                    .distanceKm(dist)
                    .relevanceScore(hit.getDouble("_score"))
                    .source("elasticsearch")
                    .build());
        }
        return results;
    }

    private List<BlogSearchResultVo> parseBlogHits(JSONObject resp, HybridSearchDto dto) {
        JSONArray hits = resp.getJSONObject("hits").getJSONArray("hits");
        List<BlogSearchResultVo> results = new ArrayList<>();
        if (hits == null) {
            return results;
        }
        for (int i = 0; i < hits.size(); i++) {
            JSONObject hit = hits.getJSONObject(i);
            JSONObject src = hit.getJSONObject("_source");
            if (src == null) {
                continue;
            }
            String content = src.getString("content");
            String snippet = content == null ? "" : content.substring(0, Math.min(content.length(), 120));
            Double dist = null;
            JSONObject loc = src.getJSONObject("location");
            if (dto.getX() != null && dto.getY() != null && loc != null) {
                dist = haversineKm(dto.getY(), dto.getX(), loc.getDoubleValue("lat"), loc.getDoubleValue("lon"));
            }
            results.add(BlogSearchResultVo.builder()
                    .id(src.getLong("id"))
                    .shopId(src.getLong("shopId"))
                    .shopName(src.getString("shopName"))
                    .userId(src.getLong("userId"))
                    .title(src.getString("title"))
                    .contentSnippet(snippet)
                    .images(src.getString("images"))
                    .liked(src.getInteger("liked"))
                    .comments(src.getInteger("comments"))
                    .distanceKm(dist)
                    .relevanceScore(hit.getDouble("_score"))
                    .source("elasticsearch")
                    .build());
        }
        return results;
    }

    private List<ShopSearchResultVo> fallbackSearchShops(HybridSearchDto dto) {
        String kw = dto.getKeyword() == null ? "" : dto.getKeyword().trim().toLowerCase();
        List<Shop> all = shopMapper.selectList(null);
        List<ShopSearchResultVo> matched = new ArrayList<>();
        for (Shop s : all) {
            if (dto.getTypeId() != null && !dto.getTypeId().equals(s.getTypeId())) {
                continue;
            }
            if (dto.getMaxAvgPrice() != null && dto.getMaxAvgPrice() > 0
                    && s.getAvgPrice() != null && s.getAvgPrice() > dto.getMaxAvgPrice()) {
                continue;
            }
            if (dto.getMinScore() != null && dto.getMinScore() > 0
                    && s.getScore() != null && s.getScore() < dto.getMinScore()) {
                continue;
            }
            if (!kw.isEmpty()) {
                String haystack = ((s.getName() == null ? "" : s.getName()) + " "
                        + (s.getArea() == null ? "" : s.getArea()) + " "
                        + (s.getAddress() == null ? "" : s.getAddress())).toLowerCase();
                if (!haystack.contains(kw)) {
                    continue;
                }
            }
            Double distKm = null;
            double geoBoost = 1.0;
            boolean hasRadiusFilter = dto.getX() != null && dto.getY() != null
                    && dto.getRadiusKm() != null && dto.getRadiusKm() > 0;
            if (dto.getX() != null && dto.getY() != null && s.getX() != null && s.getY() != null) {
                distKm = haversineKm(dto.getY(), dto.getX(), s.getY(), s.getX());
                if (hasRadiusFilter && distKm > dto.getRadiusKm()) {
                    continue;
                }
                geoBoost = Math.exp(-Math.pow(distKm / 3.0, 2));
            } else if (hasRadiusFilter) {
                continue;
            }
            double composite = geoBoost * ((s.getScore() == null ? 40 : s.getScore()) * 0.1)
                    * Math.log(2.0 + (s.getSold() == null ? 0 : s.getSold()));
            matched.add(ShopSearchResultVo.builder()
                    .id(s.getId())
                    .name(s.getName())
                    .typeId(s.getTypeId())
                    .images(s.getImages())
                    .area(s.getArea())
                    .address(s.getAddress())
                    .avgPrice(s.getAvgPrice())
                    .sold(s.getSold())
                    .comments(s.getComments())
                    .score(s.getScore())
                    .distanceKm(distKm)
                    .relevanceScore(composite)
                    .source("mysql_fallback")
                    .build());
        }
        matched.sort(Comparator.comparing(ShopSearchResultVo::getRelevanceScore, Comparator.nullsLast(Comparator.reverseOrder())));
        return paginate(matched, dto.getPageNum(), dto.getPageSize());
    }

    private List<BlogSearchResultVo> fallbackSearchBlogs(HybridSearchDto dto) {
        String kw = dto.getKeyword() == null ? "" : dto.getKeyword().trim().toLowerCase();
        List<Blog> all = blogMapper.selectList(null);
        Map<Long, Shop> shopCache = new HashMap<>();
        List<Shop> allShops = shopMapper.selectList(null);
        if (allShops != null) {
            for (Shop s : allShops) {
                shopCache.put(s.getId(), s);
            }
        }
        List<BlogSearchResultVo> matched = new ArrayList<>();
        boolean hasRadiusFilter = dto.getX() != null && dto.getY() != null
                && dto.getRadiusKm() != null && dto.getRadiusKm() > 0;
        for (Blog b : all) {
            Shop shop = b.getShopId() == null ? null : shopCache.get(b.getShopId());
            String shopName = shop == null ? "" : shop.getName();
            if (!kw.isEmpty()) {
                String haystack = ((b.getTitle() == null ? "" : b.getTitle()) + " "
                        + (b.getContent() == null ? "" : b.getContent()) + " " + shopName).toLowerCase();
                if (!haystack.contains(kw)) {
                    continue;
                }
            }
            Double distKm = null;
            double geoBoost = 1.0;
            if (dto.getX() != null && dto.getY() != null && shop != null && shop.getX() != null && shop.getY() != null) {
                distKm = haversineKm(dto.getY(), dto.getX(), shop.getY(), shop.getX());
                if (hasRadiusFilter && distKm > dto.getRadiusKm()) {
                    continue;
                }
                geoBoost = Math.exp(-Math.pow(distKm / 5.0, 2));
            } else if (hasRadiusFilter) {
                continue;
            }
            String content = b.getContent() == null ? "" : b.getContent();
            matched.add(BlogSearchResultVo.builder()
                    .id(b.getId())
                    .shopId(b.getShopId())
                    .shopName(shopName)
                    .userId(b.getUserId())
                    .title(b.getTitle())
                    .contentSnippet(content.substring(0, Math.min(content.length(), 120)))
                    .images(b.getImages())
                    .liked(b.getLiked())
                    .comments(b.getComments())
                    .distanceKm(distKm)
                    .relevanceScore(geoBoost * Math.log(2.0 + (b.getLiked() == null ? 0 : b.getLiked())))
                    .source("mysql_fallback")
                    .build());
        }
        matched.sort(Comparator.comparing(BlogSearchResultVo::getRelevanceScore, Comparator.nullsLast(Comparator.reverseOrder())));
        return paginate(matched, dto.getPageNum(), dto.getPageSize());
    }

    public Map<String, Object> toShopDoc(Shop shop) {
        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("id", shop.getId());
        doc.put("name", shop.getName());
        doc.put("typeId", shop.getTypeId());
        doc.put("images", shop.getImages());
        doc.put("area", shop.getArea());
        doc.put("address", shop.getAddress());
        if (shop.getX() != null && shop.getY() != null) {
            doc.put("location", Map.of("lat", shop.getY(), "lon", shop.getX()));
        }
        doc.put("avgPrice", shop.getAvgPrice());
        doc.put("sold", shop.getSold());
        doc.put("comments", shop.getComments());
        doc.put("score", shop.getScore());
        doc.put("openHours", shop.getOpenHours());
        return doc;
    }

    public Map<String, Object> toBlogDoc(Blog blog, Shop shop) {
        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("id", blog.getId());
        doc.put("shopId", blog.getShopId());
        doc.put("shopName", shop == null ? "" : shop.getName());
        doc.put("userId", blog.getUserId());
        doc.put("title", blog.getTitle());
        doc.put("content", blog.getContent());
        doc.put("images", blog.getImages());
        if (shop != null && shop.getX() != null && shop.getY() != null) {
            doc.put("location", Map.of("lat", shop.getY(), "lon", shop.getX()));
        }
        doc.put("liked", blog.getLiked());
        doc.put("comments", blog.getComments());
        doc.put("createTimeEpochMs", blog.getCreateTime() == null
                ? System.currentTimeMillis()
                : blog.getCreateTime().toInstant(ZoneOffset.ofHours(8)).toEpochMilli());
        return doc;
    }

    public static double haversineKm(double lat1, double lon1, double lat2, double lon2) {
        double r = 6371.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return Math.round(r * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a)) * 100.0) / 100.0;
    }

    private <T> List<T> paginate(List<T> items, Integer pageNum, Integer pageSize) {
        int page = pageNum == null || pageNum < 1 ? 1 : pageNum;
        int size = pageSize == null || pageSize < 1 ? 10 : Math.min(pageSize, 50);
        int from = (page - 1) * size;
        if (from >= items.size()) {
            return List.of();
        }
        return items.subList(from, Math.min(items.size(), from + size));
    }

    private String loadResource(String path) {
        try {
            return new String(new ClassPathResource(path).getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to load Elasticsearch mapping resource: " + path, ex);
        }
    }
}
