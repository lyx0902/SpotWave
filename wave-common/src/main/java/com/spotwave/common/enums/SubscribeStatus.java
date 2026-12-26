package com.spotwave.common.enums;

import lombok.Getter;

/**
 * Restock arrival reminder subscription status.
 */
@Getter
public enum SubscribeStatus {

    SUBSCRIBED(1, "已订阅"),
    NOTIFIED(2, "已通知"),
    CANCELLED(3, "已取消"),
    EXPIRED(4, "已过期");

    private final Integer code;
    private final String desc;

    SubscribeStatus(Integer code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    public static SubscribeStatus fromCode(Integer code) {
        if (code == null) {
            return null;
        }
        for (SubscribeStatus status : values()) {
            if (status.code.equals(code)) {
                return status;
            }
        }
        return null;
    }
}
