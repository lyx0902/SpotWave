package com.spotwave.common.enums;

import lombok.Getter;

/**
 * Inventory reconciliation log operation type.
 */
@Getter
public enum LogType {

    DEDUCT(1, "秒杀扣减"),
    ROLLBACK(2, "失败回滚"),
    CANCEL_RESTORE(3, "取消订单回补"),
    MANUAL_COMPENSATE(4, "对账补偿"),
    RESTOCK(5, "商家补库");

    private final Integer code;
    private final String desc;

    LogType(Integer code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    public static LogType fromCode(Integer code) {
        if (code == null) {
            return null;
        }
        for (LogType type : values()) {
            if (type.code.equals(code)) {
                return type;
            }
        }
        return null;
    }
}
