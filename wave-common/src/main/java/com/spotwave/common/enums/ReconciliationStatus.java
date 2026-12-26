package com.spotwave.common.enums;

import lombok.Getter;

/**
 * Reconciliation status between Redis trace logs and persistent sharded tables.
 */
@Getter
public enum ReconciliationStatus {

    PENDING(0, "待对账"),
    MATCHED(1, "对账一致"),
    DISCREPANCY_DETECTED(2, "发现差异"),
    COMPENSATED(3, "已自动补偿"),
    MANUAL_REQUIRED(4, "需人工介入");

    private final Integer code;
    private final String desc;

    ReconciliationStatus(Integer code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    public static ReconciliationStatus fromCode(Integer code) {
        if (code == null) {
            return null;
        }
        for (ReconciliationStatus status : values()) {
            if (status.code.equals(code)) {
                return status;
            }
        }
        return null;
    }
}
