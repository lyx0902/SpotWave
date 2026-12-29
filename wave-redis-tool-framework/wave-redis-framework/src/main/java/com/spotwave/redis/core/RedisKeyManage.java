package com.spotwave.redis.core;

import com.spotwave.common.constant.WaveConstants;
import lombok.Getter;

import java.util.concurrent.TimeUnit;

/**
 * Strongly-typed SpotWave Redis key catalog.
 * Every key is automatically namespaced under the {@code spotwave:} prefix.
 */
@Getter
public enum RedisKeyManage {

    // Auth & User
    LOGIN_CODE("login:code:%s", "短信登录验证码", 5L, TimeUnit.MINUTES),
    LOGIN_CODE_COOLDOWN("login:code:cooldown:%s", "短信验证码发送冷却键(phone)", 60L, TimeUnit.SECONDS),
    LOGIN_USER_TOKEN("login:token:%s", "登录会话Token", 30L, TimeUnit.MINUTES),
    PAY_CALLBACK_NONCE("pay:callback:nonce:%s", "支付回调防重放Nonce(nonce)", 10L, TimeUnit.MINUTES),
    USER_SIGN("sign:%s:%s", "用户月度签到BitMap(userId,yyyyMM)", 90L, TimeUnit.DAYS),
    UV_DAILY("uv:daily:%s", "每日UV统计HyperLogLog(yyyyMMdd)", 30L, TimeUnit.DAYS),

    // Shop & Discovery
    SHOP_DETAIL("cache:shop:%s", "商户详情多级缓存", 30L, TimeUnit.MINUTES),
    SHOP_NULL("cache:shop:null:%s", "商户空值防穿透缓存", 2L, TimeUnit.MINUTES),
    SHOP_TYPE_LIST("cache:shop:type:list", "商户分类列表缓存", 60L, TimeUnit.MINUTES),
    SHOP_GEO("shop:geo:%s", "商户地理坐标GEO索引(typeId)", 30L, TimeUnit.DAYS),
    BLOG_LIKED("blog:liked:%s", "探店笔记点赞ZSet(blogId)", 30L, TimeUnit.DAYS),
    FOLLOW_SET("follow:%s", "用户关注集合(userId)", 30L, TimeUnit.DAYS),
    FEED_INBOX("feed:%s", "用户关注Feed流收件箱(userId)", 30L, TimeUnit.DAYS),

    // Voucher & Seckill
    SECKILL_STOCK("seckill:stock:%s", "秒杀券实时库存(voucherId)", 7L, TimeUnit.DAYS),
    SECKILL_VOUCHER_META("seckill:voucher:meta:%s", "秒杀券元数据缓存(voucherId)", 7L, TimeUnit.DAYS),
    SECKILL_ORDER_USERS("seckill:order:users:%s", "秒杀一人一单用户集合(voucherId)", 7L, TimeUnit.DAYS),
    SECKILL_TRACE_LOG("seckill:trace:log:%s", "秒杀库存扣减与回滚追踪Hash(voucherId)", 14L, TimeUnit.DAYS),
    SECKILL_ORDER_STATUS("seckill:order:status:%s", "秒杀异步下单轮询状态(orderId)", 24L, TimeUnit.HOURS),
    SECKILL_ACCESS_TOKEN("seckill:access:token:%s:%s", "秒杀前置资格令牌(voucherId,userId)", 5L, TimeUnit.MINUTES),
    SECKILL_ACCESS_QUOTA("seckill:access:quota:%s", "秒杀前置资格配额(voucherId)", 24L, TimeUnit.HOURS),

    // Operational Growth
    SHOP_TOP_BUYER_DAILY("ops:shop:top_buyer:%s:%s", "店铺每日Top买家ZSet(shopId,yyyyMMdd)", 14L, TimeUnit.DAYS),
    VOUCHER_SUBSCRIBE_USERS("ops:voucher:subscribe:users:%s", "售罄到券提醒订阅用户ZSet(voucherId)", 30L, TimeUnit.DAYS),
    VOUCHER_SUBSCRIBE_DETAIL("ops:voucher:subscribe:detail:%s:%s", "到券提醒订阅状态Hash(voucherId,userId)", 30L, TimeUnit.DAYS),
    VOUCHER_USER_SUBSCRIPTIONS("ops:voucher:user_subs:%s", "用户已订阅优惠券集合(userId)", 30L, TimeUnit.DAYS),
    REMINDER_SENT_DEDUP("ops:reminder:dedup:%s:%s", "开抢前2分钟提醒去重键(voucherId,userId)", 24L, TimeUnit.HOURS),
    REMINDER_USER_FREQ("ops:reminder:freq:%s:%s", "用户每日提醒频控计数(userId,yyyyMMdd)", 24L, TimeUnit.HOURS),

    // Rate Limit & Infrastructure
    RATE_LIMIT_SLIDING("ratelimit:sliding:%s:%s", "滑动窗口限流键(dimension,subject)", 5L, TimeUnit.MINUTES),
    RATE_LIMIT_BUCKET("ratelimit:bucket:%s:%s", "令牌桶限流键(dimension,subject)", 5L, TimeUnit.MINUTES),
    RATE_LIMIT_BLACKLIST("ratelimit:blacklist:%s", "限流永久黑名单集合(dimension)", 7L, TimeUnit.DAYS),
    RATE_LIMIT_TEMP_BLACKLIST("ratelimit:blacklist:temp:%s:%s", "限流临时黑名单独立键(dimension,subject)", 5L, TimeUnit.MINUTES),
    RATE_LIMIT_WHITELIST("ratelimit:whitelist:%s", "限流白名单集合(dimension)", 7L, TimeUnit.DAYS),
    RATE_LIMIT_VIOLATION("ratelimit:violation:%s:%s", "限流违规计数(dimension,subject)", 10L, TimeUnit.MINUTES),
    MQ_CONSUME_DEDUP("mq:dedup:%s:%s", "Kafka消费幂等去重键(group,messageId)", 24L, TimeUnit.HOURS),
    REPEAT_LIMIT_FLAG("repeat_limit:flag:%s", "防重复提交占位键(key)", 10L, TimeUnit.SECONDS),
    SNOWFLAKE_SLOT("id_gen:snowflake_slot", "雪花算法工作节点分配槽位", 365L, TimeUnit.DAYS),

    // AI Assistant (U6)
    AI_CONVERSATION_MEMORY("ai:memory:%s:%s", "AI助手多轮对话记忆(userId,sessionId)", 120L, TimeUnit.MINUTES),
    AI_RAG_BLOG_VECTORS("ai:rag:blogs", "AI探店笔记向量库Hash", 30L, TimeUnit.DAYS);

    private final String pattern;
    private final String description;
    private final long defaultTtl;
    private final TimeUnit defaultTimeUnit;

    RedisKeyManage(String pattern, String description, long defaultTtl, TimeUnit defaultTimeUnit) {
        this.pattern = WaveConstants.REDIS_PREFIX + pattern;
        this.description = description;
        this.defaultTtl = defaultTtl;
        this.defaultTimeUnit = defaultTimeUnit;
    }

    public static RedisKeyManage fromPattern(String pattern) {
        for (RedisKeyManage value : values()) {
            if (value.pattern.equals(pattern)) {
                return value;
            }
        }
        throw new IllegalArgumentException("Unknown RedisKeyManage pattern: " + pattern);
    }
}
