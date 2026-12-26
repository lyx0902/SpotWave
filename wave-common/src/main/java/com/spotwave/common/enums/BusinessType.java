package com.spotwave.common.enums;

import lombok.Getter;

/**
 * Business scenario classification for reconciliation logs and alerts.
 */
@Getter
public enum BusinessType {

    SECKILL_ORDER(1, "秒杀下单"),
    ORDER_CANCEL(2, "订单取消"),
    ORDER_TIMEOUT(3, "订单超时关闭"),
    RECONCILIATION(4, "定时对账补偿"),
    VOUCHER_RESTOCK(5, "优惠券库存变更");

    private final Integer code;
    private final String desc;

    BusinessType(Integer code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    public static BusinessType fromCode(Integer code) {
        if (code == null) {
            return null;
        }
        for (BusinessType type : values()) {
            if (type.code.equals(code)) {
                return type;
            }
        }
        return null;
    }
}
