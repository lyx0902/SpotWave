package com.spotwave.common.enums;

import lombok.Getter;

/**
 * Voucher order lifecycle finite state machine (U2):
 * UNPAID(1) -> PAID(2) | CANCELLED(3) | TIMEOUT_CLOSED(4)
 * PAID(2)   -> REFUNDED(5) | CANCELLED(3) | VERIFIED(6)
 */
@Getter
public enum OrderStatus {

    UNPAID(1, "未支付"),
    PAID(2, "已支付"),
    CANCELLED(3, "已取消"),
    TIMEOUT_CLOSED(4, "超时自动关单"),
    REFUNDED(5, "已退款"),
    VERIFIED(6, "已核销");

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

    public boolean canTransitionTo(OrderStatus target) {
        if (target == null) {
            return false;
        }
        return switch (this) {
            case UNPAID -> target == PAID || target == CANCELLED || target == TIMEOUT_CLOSED;
            case PAID -> target == REFUNDED || target == CANCELLED || target == VERIFIED;
            case CANCELLED, TIMEOUT_CLOSED, REFUNDED, VERIFIED -> false;
        };
    }

    public boolean isTerminal() {
        return this == CANCELLED || this == TIMEOUT_CLOSED || this == REFUNDED || this == VERIFIED;
    }
}
