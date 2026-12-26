package com.spotwave.common.enums;

import lombok.Getter;

/**
 * Voucher shelf lifecycle status.
 */
@Getter
public enum VoucherStatus {

    ON_SHELF(1, "上架中"),
    OFF_SHELF(2, "已下架"),
    EXPIRED(3, "已过期");

    private final Integer code;
    private final String desc;

    VoucherStatus(Integer code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    public static VoucherStatus fromCode(Integer code) {
        if (code == null) {
            return null;
        }
        for (VoucherStatus status : values()) {
            if (status.code.equals(code)) {
                return status;
            }
        }
        return null;
    }
}
