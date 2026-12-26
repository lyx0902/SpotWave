package com.spotwave.common.enums;

import lombok.Getter;

/**
 * Voucher stock adjustment mode.
 */
@Getter
public enum StockUpdateType {

    INCREASE(1, "增加库存"),
    DECREASE(2, "扣减库存"),
    RESET(3, "重置库存");

    private final Integer code;
    private final String desc;

    StockUpdateType(Integer code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    public static StockUpdateType fromCode(Integer code) {
        if (code == null) {
            return null;
        }
        for (StockUpdateType type : values()) {
            if (type.code.equals(code)) {
                return type;
            }
        }
        return null;
    }
}
