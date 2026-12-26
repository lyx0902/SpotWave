package com.spotwave.common.enums;

import lombok.Getter;

/**
 * SpotWave unified response status codes.
 */
@Getter
public enum BaseCode {

    SUCCESS(200, "操作成功"),
    PARAMETER_ERROR(400, "请求参数无效"),
    UNAUTHORIZED(401, "未登录或令牌已过期"),
    FORBIDDEN(403, "无权访问该资源"),
    NOT_FOUND(404, "目标资源不存在"),
    METHOD_NOT_ALLOWED(405, "请求方法不支持"),
    CONFLICT(409, "数据状态冲突"),
    TOO_MANY_REQUESTS(429, "请求过于频繁，请稍后再试"),
    SYSTEM_ERROR(500, "系统内部繁忙，请稍后重试"),

    // User & Auth (1000-1999)
    USER_NOT_EXIST(1001, "用户不存在"),
    PHONE_FORMAT_INVALID(1002, "手机号格式不正确"),
    VERIFY_CODE_INVALID(1003, "验证码错误或已失效"),
    PASSWORD_INVALID(1004, "账号或密码不正确"),
    PHONE_ALREADY_REGISTERED(1005, "该手机号已注册"),
    USER_LEVEL_NOT_ELIGIBLE(1006, "当前会员等级不满足活动参与条件"),

    // Shop & Blog (2000-2999)
    SHOP_NOT_EXIST(2001, "商户信息不存在"),
    BLOG_NOT_EXIST(2002, "探店笔记不存在"),
    FILE_UPLOAD_FAILED(2003, "文件上传失败"),

    // Voucher & Seckill (3000-3999)
    VOUCHER_NOT_EXIST(3001, "优惠券不存在"),
    VOUCHER_OFF_SHELF(3002, "优惠券已下架"),
    SECKILL_NOT_STARTED(3003, "秒杀活动尚未开始"),
    SECKILL_ALREADY_ENDED(3004, "秒杀活动已结束"),
    SECKILL_STOCK_NOT_ENOUGH(3005, "优惠券库存不足"),
    SECKILL_REPEAT_ORDER(3006, "每位用户仅限抢购一单"),
    SECKILL_ACCESS_TOKEN_INVALID(3007, "秒杀资格令牌无效或已失效"),
    SECKILL_ACCESS_TOKEN_LIMIT(3008, "当前抢购人数过多，未能获取秒杀资格"),
    SECKILL_PROCESSING(3009, "抢购请求已受理，订单正在异步创建中"),
    VOUCHER_NOT_SOLD_OUT(3010, "当前优惠券仍有库存，可直接下单"),
    SUBSCRIBE_ALREADY_EXISTS(3011, "您已订阅该优惠券的到券提醒"),

    // Order & Reconciliation (4000-4999)
    ORDER_NOT_EXIST(4001, "订单不存在"),
    ORDER_ROUTER_NOT_EXIST(4002, "订单路由映射不存在"),
    ORDER_STATUS_INVALID(4003, "当前订单状态不支持此操作"),
    ORDER_CANCEL_FORBIDDEN(4004, "无权取消他人订单"),
    ORDER_CREATE_FAILED(4005, "订单持久化失败"),
    STOCK_ROLLBACK_FAILED(4006, "库存缓存回滚失败"),
    RECONCILIATION_FAILED(4007, "对账补偿处理失败"),

    // Infrastructure & Distributed Framework (5000-5999)
    LOCK_ACQUIRE_TIMEOUT(5001, "获取分布式锁超时，请稍后重试"),
    REPEAT_EXECUTE_LIMITED(5002, "请勿重复提交相同请求"),
    RATE_LIMIT_EXCEEDED(5003, "触发系统限流保护，请稍后重试"),
    RATE_LIMIT_BLACKLISTED(5004, "当前访问主体已被列入风控黑名单"),
    ID_GENERATOR_ERROR(5005, "分布式ID生成服务异常"),
    REDIS_SCRIPT_ERROR(5006, "Redis Lua 脚本执行异常"),
    MQ_SEND_ERROR(5007, "消息投递失败"),
    DELAY_QUEUE_ERROR(5008, "延迟队列投递异常");

    private final Integer code;
    private final String msg;

    BaseCode(Integer code, String msg) {
        this.code = code;
        this.msg = msg;
    }

    public static BaseCode fromCode(Integer code) {
        if (code == null) {
            return SYSTEM_ERROR;
        }
        for (BaseCode value : values()) {
            if (value.code.equals(code)) {
                return value;
            }
        }
        return SYSTEM_ERROR;
    }
}
