package com.spotwave.redisson.common.handle;

import com.spotwave.common.constant.LockConstants;
import com.spotwave.common.constant.RepeatExecuteLimitConstants;
import com.spotwave.redisson.common.enums.LockInfoType;

import java.util.EnumMap;
import java.util.Map;

/**
 * Factory providing {@link LockInfoHandle} implementations by {@link LockInfoType}.
 */
public class LockInfoHandleFactory {

    private final Map<LockInfoType, LockInfoHandle> registry = new EnumMap<>(LockInfoType.class);

    public LockInfoHandleFactory() {
        registry.put(LockInfoType.SERVICE_LOCK, new AbstractLockInfoHandle() {
            @Override
            protected String getLockPrefixName() {
                return LockConstants.LOCK_PREFIX;
            }
        });
        registry.put(LockInfoType.REPEAT_EXECUTE_LIMIT, new AbstractLockInfoHandle() {
            @Override
            protected String getLockPrefixName() {
                return RepeatExecuteLimitConstants.REPEAT_PREFIX;
            }
        });
    }

    public LockInfoHandle getLockInfoHandle(LockInfoType type) {
        LockInfoHandle handle = registry.get(type);
        if (handle == null) {
            throw new IllegalArgumentException("Unsupported LockInfoType: " + type);
        }
        return handle;
    }
}
