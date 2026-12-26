package com.spotwave.common.enums;

import lombok.Getter;

/**
 * Voucher order lifecycle status.
 */
@Getter
public enum OrderStatus {

    UNPAID(1, "未支付"),
    PAID(2, "已支付"),
    VERIFIED(3, "已核销"),
    CANCELLED(4, "已取消"),
    REFUNDING(5, "退款中"),
    REFUNDED(6, "已退款");

    private final Integer code;
    private final String desc;

    OrderStatus(Integer code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    public static OrderStatus fromCode(Integer code) {
        if (code == null) {
            return null;
        }
        for (OrderStatus status : values()) {
            if (status.code.equals(code)) {
                return status;
            }
        }
        return null;
    }

    public boolean canCancel() {
        return this == UNPAID || this == PAID;
    }
}
