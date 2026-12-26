package com.spotwave.redis.ratelimit.extension;

import com.spotwave.redis.ratelimit.config.RateLimitProperties;
import com.spotwave.redis.ratelimit.enums.RateLimitDimension;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Dynamic rate-limit threshold provider supporting runtime updates without service restarts.
 */
public interface DynamicThresholdProvider {

    int resolveLimit(String scene, RateLimitDimension dimension, int defaultLimit);

    void updateThreshold(String key, int newLimit);

    class Default implements DynamicThresholdProvider {

        private final RateLimitProperties properties;
        private final Map<String, Integer> runtimeOverrides = new ConcurrentHashMap<>();

        public Default(RateLimitProperties properties) {
            this.properties = properties;
        }

        @Override
        public int resolveLimit(String scene, RateLimitDimension dimension, int defaultLimit) {
            String composite = scene + ":" + dimension.name();
            Integer runtime = runtimeOverrides.get(composite);
            if (runtime != null && runtime > 0) {
                return runtime;
            }
            runtime = runtimeOverrides.get(scene);
            if (runtime != null && runtime > 0) {
                return runtime;
            }
            Map<String, Integer> configured = properties.getDynamicThresholds();
            if (configured != null) {
                Integer cfg = configured.get(composite);
                if (cfg != null && cfg > 0) {
                    return cfg;
                }
                cfg = configured.get(scene);
                if (cfg != null && cfg > 0) {
                    return cfg;
                }
            }
            return defaultLimit;
        }

        @Override
        public void updateThreshold(String key, int newLimit) {
            if (newLimit > 0) {
                runtimeOverrides.put(key, newLimit);
            } else {
                runtimeOverrides.remove(key);
            }
        }
    }
}
