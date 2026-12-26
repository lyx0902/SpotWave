package com.spotwave.common.enums;

import lombok.Getter;

/**
 * Seckill order Redis Lua rollback operation mode.
 */
@Getter
public enum SeckillOrderOperate {

    DEDUCT(1, "扣减库存并登记购买用户"),
    ROLLBACK_STOCK_ONLY(2, "仅失效或回滚库存缓存"),
    ROLLBACK_STOCK_AND_USER(3, "失效库存缓存并移除一人一单标记"),
    CANCEL_RESTORE(4, "取消订单回补库存并移除一人一单标记");

    private final Integer code;
    private final String desc;

    SeckillOrderOperate(Integer code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    public static SeckillOrderOperate fromCode(Integer code) {
        if (code == null) {
            return null;
        }
        for (SeckillOrderOperate operate : values()) {
            if (operate.code.equals(code)) {
                return operate;
            }
        }
        return null;
    }
}
