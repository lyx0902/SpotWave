package com.spotwave.redis.common.serializer;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.alibaba.fastjson2.JSONReader;
import com.alibaba.fastjson2.JSONWriter;
import com.alibaba.fastjson2.filter.Filter;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.data.redis.serializer.SerializationException;

import java.nio.charset.StandardCharsets;

/**
 * Fastjson2-backed RedisSerializer for SpotWave using a strict AutoType package allowlist.
 */
public class Fastjson2JsonRedisSerializer<T> implements RedisSerializer<T> {

    private static final String ALLOWED_PACKAGE_PREFIX = "com.spotwave.";
    private static final Filter SAFE_AUTO_TYPE_FILTER = JSONReader.autoTypeFilter(ALLOWED_PACKAGE_PREFIX);

    private final Class<T> clazz;

    public Fastjson2JsonRedisSerializer(Class<T> clazz) {
        this.clazz = clazz;
    }

    @Override
    public byte[] serialize(T value) throws SerializationException {
        if (value == null) {
            return new byte[0];
        }
        try {
            return JSON.toJSONString(value, JSONWriter.Feature.WriteClassName).getBytes(StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw new SerializationException("Fastjson2 serialization failed: " + ex.getMessage(), ex);
        }
    }

    @Override
    public T deserialize(byte[] bytes) throws SerializationException {
        if (bytes == null || bytes.length == 0) {
            return null;
        }
        try {
            String str = new String(bytes, StandardCharsets.UTF_8);
            T parsed = JSON.parseObject(str, clazz, SAFE_AUTO_TYPE_FILTER);
            if (parsed instanceof JSONObject obj && obj.containsKey("@type")) {
                String declaredType = obj.getString("@type");
                if (declaredType != null && !declaredType.startsWith(ALLOWED_PACKAGE_PREFIX)) {
                    throw new SerializationException("Blocked untrusted Fastjson2 @type: " + declaredType);
                }
            }
            return parsed;
        } catch (SerializationException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new SerializationException("Fastjson2 deserialization failed: " + ex.getMessage(), ex);
        }
    }
}
