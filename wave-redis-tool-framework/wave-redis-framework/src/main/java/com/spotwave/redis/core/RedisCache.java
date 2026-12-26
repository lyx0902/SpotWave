package com.spotwave.redis.core;

import com.alibaba.fastjson2.JSON;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.geo.Circle;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.BitFieldSubCommands;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.data.redis.core.script.RedisScript;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Unified SpotWave Redis cache facade wrapping StringRedisTemplate with Fastjson2 serialization.
 */
@Slf4j
public class RedisCache {

    private final StringRedisTemplate stringRedisTemplate;

    public RedisCache(StringRedisTemplate stringRedisTemplate) {
        this.stringRedisTemplate = stringRedisTemplate;
    }

    public StringRedisTemplate getStringRedisTemplate() {
        return stringRedisTemplate;
    }

    // ---- Key / String Operations ----

    public void set(RedisKeyBuild key, String value) {
        stringRedisTemplate.opsForValue().set(key.getRelKey(), value);
    }

    public void set(RedisKeyBuild key, String value, long timeout, TimeUnit unit) {
        stringRedisTemplate.opsForValue().set(key.getRelKey(), value, timeout, unit);
    }

    public void setJson(RedisKeyBuild key, Object value, long timeout, TimeUnit unit) {
        stringRedisTemplate.opsForValue().set(key.getRelKey(), JSON.toJSONString(value), timeout, unit);
    }

    public void setJson(RedisKeyBuild key, Object value) {
        stringRedisTemplate.opsForValue().set(key.getRelKey(), JSON.toJSONString(value));
    }

    public Boolean setIfAbsent(RedisKeyBuild key, String value, long timeout, TimeUnit unit) {
        return stringRedisTemplate.opsForValue().setIfAbsent(key.getRelKey(), value, timeout, unit);
    }

    public String get(RedisKeyBuild key) {
        return stringRedisTemplate.opsForValue().get(key.getRelKey());
    }

    public <T> T getJson(RedisKeyBuild key, Class<T> clazz) {
        String raw = get(key);
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return JSON.parseObject(raw, clazz);
    }

    public <T> List<T> getJsonList(RedisKeyBuild key, Class<T> clazz) {
        String raw = get(key);
        if (raw == null || raw.isBlank()) {
            return Collections.emptyList();
        }
        return JSON.parseArray(raw, clazz);
    }

    public Long increment(RedisKeyBuild key, long delta) {
        return stringRedisTemplate.opsForValue().increment(key.getRelKey(), delta);
    }

    public Boolean hasKey(RedisKeyBuild key) {
        return stringRedisTemplate.hasKey(key.getRelKey());
    }

    public Boolean expire(RedisKeyBuild key, long timeout, TimeUnit unit) {
        return stringRedisTemplate.expire(key.getRelKey(), timeout, unit);
    }

    public Boolean delete(RedisKeyBuild key) {
        return stringRedisTemplate.delete(key.getRelKey());
    }

    public Long delete(Collection<String> keys) {
        if (keys == null || keys.isEmpty()) {
            return 0L;
        }
        return stringRedisTemplate.delete(keys);
    }

    public Set<String> keys(String pattern) {
        Set<String> result = stringRedisTemplate.keys(pattern);
        return result == null ? Collections.emptySet() : result;
    }

    // ---- Hash Operations ----

    public void hPut(RedisKeyBuild key, String field, String value) {
        stringRedisTemplate.opsForHash().put(key.getRelKey(), field, value);
    }

    public void hPutAll(RedisKeyBuild key, Map<String, String> values) {
        stringRedisTemplate.opsForHash().putAll(key.getRelKey(), values);
    }

    public Object hGet(RedisKeyBuild key, String field) {
        return stringRedisTemplate.opsForHash().get(key.getRelKey(), field);
    }

    public Map<Object, Object> hEntries(RedisKeyBuild key) {
        return stringRedisTemplate.opsForHash().entries(key.getRelKey());
    }

    public Long hDelete(RedisKeyBuild key, Object... fields) {
        return stringRedisTemplate.opsForHash().delete(key.getRelKey(), fields);
    }

    // ---- Set Operations ----

    public Long sAdd(RedisKeyBuild key, String... values) {
        return stringRedisTemplate.opsForSet().add(key.getRelKey(), values);
    }

    public Long sRemove(RedisKeyBuild key, Object... values) {
        return stringRedisTemplate.opsForSet().remove(key.getRelKey(), values);
    }

    public Boolean sIsMember(RedisKeyBuild key, String value) {
        return stringRedisTemplate.opsForSet().isMember(key.getRelKey(), value);
    }

    public Set<String> sMembers(RedisKeyBuild key) {
        Set<String> members = stringRedisTemplate.opsForSet().members(key.getRelKey());
        return members == null ? Collections.emptySet() : members;
    }

    public Set<String> sIntersect(RedisKeyBuild key1, RedisKeyBuild key2) {
        Set<String> result = stringRedisTemplate.opsForSet().intersect(key1.getRelKey(), key2.getRelKey());
        return result == null ? Collections.emptySet() : result;
    }

    public Long sSize(RedisKeyBuild key) {
        Long size = stringRedisTemplate.opsForSet().size(key.getRelKey());
        return size == null ? 0L : size;
    }

    // ---- ZSet Operations ----

    public Boolean zAdd(RedisKeyBuild key, String member, double score) {
        return stringRedisTemplate.opsForZSet().add(key.getRelKey(), member, score);
    }

    public Double zIncrementScore(RedisKeyBuild key, String member, double delta) {
        return stringRedisTemplate.opsForZSet().incrementScore(key.getRelKey(), member, delta);
    }

    public Double zScore(RedisKeyBuild key, String member) {
        return stringRedisTemplate.opsForZSet().score(key.getRelKey(), member);
    }

    public Long zRemove(RedisKeyBuild key, Object... members) {
        return stringRedisTemplate.opsForZSet().remove(key.getRelKey(), members);
    }

    public Long zCard(RedisKeyBuild key) {
        Long count = stringRedisTemplate.opsForZSet().zCard(key.getRelKey());
        return count == null ? 0L : count;
    }

    public Set<String> zRange(RedisKeyBuild key, long start, long end) {
        Set<String> result = stringRedisTemplate.opsForZSet().range(key.getRelKey(), start, end);
        return result == null ? Collections.emptySet() : result;
    }

    public Set<ZSetOperations.TypedTuple<String>> zReverseRangeWithScores(RedisKeyBuild key, long start, long end) {
        Set<ZSetOperations.TypedTuple<String>> result =
                stringRedisTemplate.opsForZSet().reverseRangeWithScores(key.getRelKey(), start, end);
        return result == null ? Collections.emptySet() : result;
    }

    public Set<ZSetOperations.TypedTuple<String>> zReverseRangeByScoreWithScores(
            RedisKeyBuild key, double min, double max, long offset, long count) {
        Set<ZSetOperations.TypedTuple<String>> result =
                stringRedisTemplate.opsForZSet().reverseRangeByScoreWithScores(key.getRelKey(), min, max, offset, count);
        return result == null ? Collections.emptySet() : result;
    }

    // ---- GEO Operations ----

    public Long geoAdd(RedisKeyBuild key, Point point, String member) {
        return stringRedisTemplate.opsForGeo().add(key.getRelKey(), point, member);
    }

    public Long geoAdd(RedisKeyBuild key, List<RedisGeoCommands.GeoLocation<String>> locations) {
        return stringRedisTemplate.opsForGeo().add(key.getRelKey(), locations);
    }

    public GeoResults<RedisGeoCommands.GeoLocation<String>> geoSearch(
            RedisKeyBuild key, Point center, Distance radius, long limit) {
        RedisGeoCommands.GeoRadiusCommandArgs args = RedisGeoCommands.GeoRadiusCommandArgs
                .newGeoRadiusArgs()
                .includeDistance()
                .sortAscending()
                .limit(limit);
        return stringRedisTemplate.opsForGeo().radius(key.getRelKey(), new Circle(center, radius), args);
    }

    // ---- BitMap & HyperLogLog Operations ----

    public Boolean setBit(RedisKeyBuild key, long offset, boolean value) {
        return stringRedisTemplate.opsForValue().setBit(key.getRelKey(), offset, value);
    }

    public Boolean getBit(RedisKeyBuild key, long offset) {
        return stringRedisTemplate.opsForValue().getBit(key.getRelKey(), offset);
    }

    public List<Long> bitField(RedisKeyBuild key, BitFieldSubCommands commands) {
        List<Long> res = stringRedisTemplate.opsForValue().bitField(key.getRelKey(), commands);
        return res == null ? Collections.emptyList() : res;
    }

    public Long pfAdd(RedisKeyBuild key, String... values) {
        return stringRedisTemplate.opsForHyperLogLog().add(key.getRelKey(), values);
    }

    public Long pfCount(RedisKeyBuild key) {
        Long count = stringRedisTemplate.opsForHyperLogLog().size(key.getRelKey());
        return count == null ? 0L : count;
    }

    // ---- Lua Script Execution ----

    public <T> T executeScript(RedisScript<T> script, List<String> keys, Object... args) {
        return stringRedisTemplate.execute(script, keys, args);
    }
}
