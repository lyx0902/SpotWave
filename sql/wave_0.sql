-- ============================================================================
-- SpotWave Sharded Schema & Seed Data: Database wave_0
-- Total Physical Tables: 23 (7 Broadcast Tables + 8 x 2 Sharded Tables)
-- Charset: utf8mb4 / utf8mb4_unicode_ci
-- ============================================================================

CREATE DATABASE IF NOT EXISTS `wave_0` DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE `wave_0`;

SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

-- ----------------------------------------------------------------------------
-- Section 1: 7 Broadcast Tables
-- ----------------------------------------------------------------------------

DROP TABLE IF EXISTS `tb_shop_type`;
CREATE TABLE `tb_shop_type` (
    `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `name`        VARCHAR(32)     NOT NULL COMMENT '商户分类名称',
    `icon`        VARCHAR(255)    DEFAULT '' COMMENT '分类图标路径',
    `sort`        INT UNSIGNED    DEFAULT 0 COMMENT '展示排序值',
    `create_time` DATETIME        DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` DATETIME        DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='商户分类广播表';

DROP TABLE IF EXISTS `tb_shop`;
CREATE TABLE `tb_shop` (
    `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '商户主键ID',
    `name`        VARCHAR(128)    NOT NULL COMMENT '商户名称',
    `type_id`     BIGINT UNSIGNED NOT NULL COMMENT '所属分类ID',
    `images`      VARCHAR(1024)   NOT NULL COMMENT '商户实景图，逗号分隔',
    `area`        VARCHAR(128)    DEFAULT '' COMMENT '所属商圈',
    `address`     VARCHAR(255)    NOT NULL COMMENT '详细地址',
    `x`           DOUBLE UNSIGNED NOT NULL COMMENT '经度',
    `y`           DOUBLE UNSIGNED NOT NULL COMMENT '纬度',
    `avg_price`   BIGINT UNSIGNED DEFAULT 0 COMMENT '人均消费(分)',
    `sold`        INT UNSIGNED    NOT NULL DEFAULT 0 COMMENT '累计销量',
    `comments`    INT UNSIGNED    NOT NULL DEFAULT 0 COMMENT '评价总数',
    `score`       INT UNSIGNED    NOT NULL DEFAULT 45 COMMENT '综合评分(1-50, 45表示4.5分)',
    `open_hours`  VARCHAR(64)     DEFAULT '10:00-22:00' COMMENT '营业时间',
    `create_time` DATETIME        DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` DATETIME        DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    KEY `idx_shop_type_id` (`type_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='本地商户广播表';

DROP TABLE IF EXISTS `tb_blog`;
CREATE TABLE `tb_blog` (
    `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '探店笔记ID',
    `shop_id`     BIGINT          NOT NULL COMMENT '关联商户ID',
    `user_id`     BIGINT UNSIGNED NOT NULL COMMENT '发布用户ID',
    `title`       VARCHAR(255)    NOT NULL COMMENT '笔记标题',
    `images`      VARCHAR(2048)   NOT NULL COMMENT '笔记配图，最多9张逗号分隔',
    `content`     VARCHAR(4096)   NOT NULL COMMENT '笔记正文',
    `liked`       INT UNSIGNED    DEFAULT 0 COMMENT '点赞数',
    `comments`    INT UNSIGNED    DEFAULT 0 COMMENT '评论数',
    `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    KEY `idx_blog_user_id` (`user_id`),
    KEY `idx_blog_shop_id` (`shop_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='探店笔记广播表';

DROP TABLE IF EXISTS `tb_blog_comments`;
CREATE TABLE `tb_blog_comments` (
    `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '评论主键',
    `user_id`     BIGINT UNSIGNED NOT NULL COMMENT '评论用户ID',
    `blog_id`     BIGINT UNSIGNED NOT NULL COMMENT '探店笔记ID',
    `parent_id`   BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '一级评论ID，0表示根评论',
    `answer_id`   BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '被回复评论ID',
    `content`     VARCHAR(512)    NOT NULL COMMENT '评论内容',
    `liked`       INT UNSIGNED    DEFAULT 0 COMMENT '点赞数',
    `status`      TINYINT UNSIGNED DEFAULT 0 COMMENT '状态：0正常 1举报待审 2屏蔽',
    `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    KEY `idx_comments_blog_id` (`blog_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='探店笔记评论广播表';

DROP TABLE IF EXISTS `tb_follow`;
CREATE TABLE `tb_follow` (
    `id`             BIGINT          NOT NULL AUTO_INCREMENT COMMENT '主键',
    `user_id`        BIGINT UNSIGNED NOT NULL COMMENT '发起关注的用户ID',
    `follow_user_id` BIGINT UNSIGNED NOT NULL COMMENT '被关注用户ID',
    `create_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '关注时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_follow_pair` (`user_id`, `follow_user_id`),
    KEY `idx_follow_target` (`follow_user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户关注关系广播表';

DROP TABLE IF EXISTS `tb_sign`;
CREATE TABLE `tb_sign` (
    `id`        BIGINT UNSIGNED  NOT NULL AUTO_INCREMENT COMMENT '主键',
    `user_id`   BIGINT UNSIGNED  NOT NULL COMMENT '用户ID',
    `year`      YEAR             NOT NULL COMMENT '签到年份',
    `month`     TINYINT          NOT NULL COMMENT '签到月份(1-12)',
    `date`      DATE             NOT NULL COMMENT '签到日期',
    `is_backup` TINYINT UNSIGNED DEFAULT 0 COMMENT '是否补签：0否 1是',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_sign_user_date` (`user_id`, `date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户签到明细广播表';

DROP TABLE IF EXISTS `tb_rollback_failure_log`;
CREATE TABLE `tb_rollback_failure_log` (
    `id`           BIGINT UNSIGNED  NOT NULL COMMENT '主键ID(Snowflake)',
    `order_id`     BIGINT UNSIGNED  NOT NULL COMMENT '关联订单ID',
    `user_id`      BIGINT UNSIGNED  NOT NULL COMMENT '关联用户ID',
    `voucher_id`   BIGINT UNSIGNED  NOT NULL COMMENT '关联优惠券ID',
    `trace_id`     VARCHAR(64)      NOT NULL DEFAULT '' COMMENT '链路追踪ID',
    `operate_type` TINYINT UNSIGNED NOT NULL DEFAULT 3 COMMENT '回滚操作类型',
    `reason`       VARCHAR(512)     NOT NULL COMMENT '失败原因摘要',
    `payload`      TEXT             COMMENT '回滚上下文JSON',
    `retry_count`  INT UNSIGNED     NOT NULL DEFAULT 0 COMMENT '已重试次数',
    `alert_sent`   TINYINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '是否已发送告警：0否 1是',
    `status`       TINYINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '处理状态：0待处理 1已补偿 2已人工关闭',
    `create_time`  DATETIME         NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`  DATETIME         NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    KEY `idx_rollback_order_id` (`order_id`),
    KEY `idx_rollback_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='秒杀回滚失败审计与告警广播表';

-- ----------------------------------------------------------------------------
-- Section 2: 8 Logical Sharded Table Groups (16 Physical Tables per DB)
-- ----------------------------------------------------------------------------

-- 1. tb_user (DB: id % 2, Table: id.intdiv(2) % 2)
DROP TABLE IF EXISTS `tb_user_0`;
CREATE TABLE `tb_user_0` (
    `id`          BIGINT UNSIGNED NOT NULL COMMENT '用户主键ID',
    `phone`       VARCHAR(16)     NOT NULL COMMENT '手机号',
    `password`    VARCHAR(128)    DEFAULT '' COMMENT '加密密码',
    `nick_name`   VARCHAR(64)     DEFAULT '' COMMENT '用户昵称',
    `icon`        VARCHAR(255)    DEFAULT '' COMMENT '头像URL',
    `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_user_phone_0` (`phone`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户分片表_0';

DROP TABLE IF EXISTS `tb_user_1`;
CREATE TABLE `tb_user_1` LIKE `tb_user_0`;

-- 2. tb_user_info (DB: user_id % 2, Table: user_id.intdiv(2) % 2, includes level 0-9)
DROP TABLE IF EXISTS `tb_user_info_0`;
CREATE TABLE `tb_user_info_0` (
    `user_id`     BIGINT UNSIGNED  NOT NULL COMMENT '用户ID',
    `city`        VARCHAR(64)      DEFAULT '' COMMENT '所在城市',
    `introduce`   VARCHAR(255)     DEFAULT '' COMMENT '个人简介',
    `fans`        INT UNSIGNED     DEFAULT 0 COMMENT '粉丝数',
    `followee`    INT UNSIGNED     DEFAULT 0 COMMENT '关注数',
    `gender`      TINYINT UNSIGNED DEFAULT 0 COMMENT '性别：0男 1女',
    `birthday`    DATE             DEFAULT NULL COMMENT '生日',
    `credits`     INT UNSIGNED     DEFAULT 0 COMMENT '成长积分',
    `level`       TINYINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '会员等级(0-9)',
    `create_time` DATETIME         NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` DATETIME         NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`user_id`),
    KEY `idx_user_info_level_0` (`level`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户详情分片表_0';

DROP TABLE IF EXISTS `tb_user_info_1`;
CREATE TABLE `tb_user_info_1` LIKE `tb_user_info_0`;

-- 3. tb_user_phone (DB: phone HASH_MOD 2, Table: phone HASH_MOD 2)
DROP TABLE IF EXISTS `tb_user_phone_0`;
CREATE TABLE `tb_user_phone_0` (
    `id`          BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `phone`       VARCHAR(16)     NOT NULL COMMENT '登录手机号',
    `user_id`     BIGINT UNSIGNED NOT NULL COMMENT '映射用户ID',
    `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_phone_index_0` (`phone`),
    KEY `idx_phone_user_id_0` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='手机号登录路由索引分片表_0';

DROP TABLE IF EXISTS `tb_user_phone_1`;
CREATE TABLE `tb_user_phone_1` LIKE `tb_user_phone_0`;

-- 4. tb_voucher (DB: id % 2, Table: id.intdiv(2) % 2)
DROP TABLE IF EXISTS `tb_voucher_0`;
CREATE TABLE `tb_voucher_0` (
    `id`           BIGINT UNSIGNED  NOT NULL COMMENT '优惠券主键ID',
    `shop_id`      BIGINT UNSIGNED  NOT NULL COMMENT '所属商户ID',
    `title`        VARCHAR(255)     NOT NULL COMMENT '优惠券标题',
    `sub_title`    VARCHAR(255)     DEFAULT '' COMMENT '副标题',
    `rules`        VARCHAR(1024)    DEFAULT '' COMMENT '使用规则',
    `pay_value`    BIGINT UNSIGNED  NOT NULL COMMENT '支付金额(分)',
    `actual_value` BIGINT           NOT NULL COMMENT '抵扣金额(分)',
    `type`         TINYINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '类型：0普通券 1秒杀券',
    `status`       TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '状态：1上架 2下架 3过期',
    `create_time`  DATETIME         NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`  DATETIME         NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    KEY `idx_voucher_shop_0` (`shop_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='优惠券分片表_0';

DROP TABLE IF EXISTS `tb_voucher_1`;
CREATE TABLE `tb_voucher_1` LIKE `tb_voucher_0`;

-- 5. tb_seckill_voucher (DB: voucher_id % 2, Table: voucher_id.intdiv(2) % 2)
DROP TABLE IF EXISTS `tb_seckill_voucher_0`;
CREATE TABLE `tb_seckill_voucher_0` (
    `voucher_id`     BIGINT UNSIGNED  NOT NULL COMMENT '关联优惠券ID',
    `stock`          INT              NOT NULL COMMENT '剩余实时库存',
    `init_stock`     INT              NOT NULL COMMENT '初始发布库存',
    `allowed_levels` VARCHAR(64)      DEFAULT '' COMMENT '允许参与会员等级逗号列表',
    `min_level`      TINYINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '最低准入会员等级(0-9)',
    `begin_time`     DATETIME         NOT NULL COMMENT '秒杀生效时间',
    `end_time`       DATETIME         NOT NULL COMMENT '秒杀截止时间',
    `create_time`    DATETIME         NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`    DATETIME         NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`voucher_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='秒杀优惠券扩展分片表_0';

DROP TABLE IF EXISTS `tb_seckill_voucher_1`;
CREATE TABLE `tb_seckill_voucher_1` LIKE `tb_seckill_voucher_0`;

-- 6. tb_voucher_order (DB: user_id % 2, Table: voucher_id % 2)
DROP TABLE IF EXISTS `tb_voucher_order_0`;
CREATE TABLE `tb_voucher_order_0` (
    `id`                    BIGINT           NOT NULL COMMENT '订单主键ID(Snowflake)',
    `user_id`               BIGINT UNSIGNED  NOT NULL COMMENT '下单用户ID',
    `voucher_id`            BIGINT UNSIGNED  NOT NULL COMMENT '购买优惠券ID',
    `pay_type`              TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '支付方式：1余额 2支付宝 3微信',
    `status`                TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '订单状态：1未支付 2已支付 3已取消 4超时自动关单 5已退款 6已核销',
    `reconciliation_status` TINYINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '对账状态：0待对账 1一致 2差异 3已补偿 4需人工',
    `pay_trade_no`          VARCHAR(64)      DEFAULT '' COMMENT '支付流水号',
    `create_time`           DATETIME         NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '下单时间',
    `pay_time`              DATETIME         DEFAULT NULL COMMENT '支付时间',
    `use_time`              DATETIME         DEFAULT NULL COMMENT '核销时间',
    `refund_time`           DATETIME         DEFAULT NULL COMMENT '退款时间',
    `close_time`            DATETIME         DEFAULT NULL COMMENT '关单时间',
    `update_time`           DATETIME         NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    `active_guard` TINYINT GENERATED ALWAYS AS (CASE WHEN `status` IN (1, 2, 6) THEN 1 ELSE NULL END) VIRTUAL,
    UNIQUE KEY `uk_order_user_voucher_0` (`user_id`, `voucher_id`, `active_guard`),
    KEY `idx_order_user_0` (`user_id`),
    KEY `idx_order_reconcile_0` (`reconciliation_status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='优惠券订单分片表_0';

DROP TABLE IF EXISTS `tb_voucher_order_1`;
CREATE TABLE `tb_voucher_order_1` LIKE `tb_voucher_order_0`;

-- 7. tb_voucher_order_router (DB: order_id HASH_MOD 2, Table: order_id HASH_MOD 2)
DROP TABLE IF EXISTS `tb_voucher_order_router_0`;
CREATE TABLE `tb_voucher_order_router_0` (
    `id`          BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `order_id`    BIGINT          NOT NULL COMMENT '订单ID',
    `user_id`     BIGINT UNSIGNED NOT NULL COMMENT '下单用户ID(分库键)',
    `voucher_id`  BIGINT UNSIGNED NOT NULL COMMENT '优惠券ID(分表键)',
    `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_router_order_id_0` (`order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='订单分片路由映射表_0';

DROP TABLE IF EXISTS `tb_voucher_order_router_1`;
CREATE TABLE `tb_voucher_order_router_1` LIKE `tb_voucher_order_router_0`;

-- 8. tb_voucher_reconcile_log (DB: order_id HASH_MOD 2, Table: order_id HASH_MOD 2)
DROP TABLE IF EXISTS `tb_voucher_reconcile_log_0`;
CREATE TABLE `tb_voucher_reconcile_log_0` (
    `id`                    BIGINT UNSIGNED  NOT NULL COMMENT '对账流水主键ID',
    `order_id`              BIGINT           NOT NULL COMMENT '订单ID',
    `user_id`               BIGINT UNSIGNED  NOT NULL COMMENT '用户ID',
    `voucher_id`            BIGINT UNSIGNED  NOT NULL COMMENT '优惠券ID',
    `message_id`            VARCHAR(64)      NOT NULL DEFAULT '' COMMENT 'Kafka消息唯一ID',
    `before_qty`            INT              NOT NULL DEFAULT 0 COMMENT '变更前库存',
    `change_qty`            INT              NOT NULL DEFAULT 0 COMMENT '库存变动量',
    `after_qty`             INT              NOT NULL DEFAULT 0 COMMENT '变更后库存',
    `trace_id`              VARCHAR(64)      NOT NULL DEFAULT '' COMMENT '链路追踪ID',
    `log_type`              TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '日志类型：1扣减 2回滚 3取消回补 4补偿 5补库',
    `business_type`         TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '业务类型：1秒杀下单 2订单取消 3超时关闭 4对账补偿 5补库',
    `reconciliation_status` TINYINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '对账状态：0待对账 1一致 2差异 3已补偿 4需人工',
    `remark`                VARCHAR(512)     DEFAULT '' COMMENT '备注说明',
    `create_time`           DATETIME         NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`           DATETIME         NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    KEY `idx_reconcile_order_0` (`order_id`),
    KEY `idx_reconcile_trace_0` (`trace_id`),
    KEY `idx_reconcile_voucher_0` (`voucher_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='秒杀库存对账流水分片表_0';

DROP TABLE IF EXISTS `tb_voucher_reconcile_log_1`;
CREATE TABLE `tb_voucher_reconcile_log_1` LIKE `tb_voucher_reconcile_log_0`;

-- ----------------------------------------------------------------------------
-- Section 3: Seed Data (wave_0)
-- ----------------------------------------------------------------------------

INSERT INTO `tb_shop_type` (`id`, `name`, `icon`, `sort`) VALUES
(1, '炙烤美食', 'food-grill', 1),
(2, '精品咖啡', 'coffee-cup', 2),
(3, '异国料理', 'ramen-bowl', 3),
(4, '微醺酒馆', 'craft-bar', 4),
(5, '茶叙甜点', 'dessert-tea', 5),
(6, '休闲娱乐', 'lounge-fun', 6),
(7, '运动健身', 'fitness-gym', 7),
(8, '生活美学', 'studio-art', 8);

INSERT INTO `tb_shop` (`id`, `name`, `type_id`, `images`, `area`, `address`, `x`, `y`, `avg_price`, `sold`, `comments`, `score`, `open_hours`) VALUES
(1, '潮汐炙烤屋 · 滨江旗舰店', 1, 'https://images.unsplash.com/photo-1555396273-367ea4eb4db5?w=800', '陆家嘴滨江', '滨江大道188号潮汐广场2层', 121.4998, 31.2397, 16800, 3280, 912, 48, '11:00-23:00'),
(2, '琥珀手冲咖啡实验室', 2, 'https://images.unsplash.com/photo-1501339847302-ac426a4a7cbb?w=800', '静安寺商圈', '愚园路210号院内一层', 121.4452, 31.2231, 4800, 5620, 1420, 49, '08:00-20:30'),
(3, '星屿豚骨拉面专门店', 3, 'https://images.unsplash.com/photo-1557872943-16a5ac26437e?w=800', '新天地', '马当路388号B1-16', 121.4748, 31.2196, 6900, 4190, 865, 47, '11:00-22:00'),
(4, '云端精酿微醺酒馆', 4, 'https://images.unsplash.com/photo-1514933651103-005eec06c04b?w=800', '淮海中路', '复兴中路528号顶层露台', 121.4641, 31.2149, 13500, 1890, 534, 46, '17:00-02:00'),
(5, '林间茶叙 · 宋韵点茶馆', 5, 'https://images.unsplash.com/photo-1544787219-7f47ccb76574?w=800', '衡复风貌区', '武康路96号花园洋房', 121.4368, 31.2045, 9800, 2340, 621, 49, '10:00-21:30'),
(6, '霓虹手作千层甜品铺', 5, 'https://images.unsplash.com/photo-1551024601-bec78aea704b?w=800', '徐家汇', '肇嘉浜路1111号美罗城3层', 121.4391, 31.1948, 5600, 4870, 1108, 47, '10:00-22:00');

INSERT INTO `tb_blog` (`id`, `shop_id`, `user_id`, `title`, `images`, `content`, `liked`, `comments`) VALUES
(1, 1, 1000, '滨江落日配碳火和牛，潮汐炙烤屋真的值得一刷再刷', 'https://images.unsplash.com/photo-1544025162-d76694265947?w=800', '傍晚六点坐在靠窗露台位，炭火现烤M9和牛配海盐柚子胡椒，油脂香气直接拉满，提前领一张限时秒杀代金券性价比无敌。', 128, 12),
(2, 2, 1001, '愚园路宝藏手冲｜瑰夏冷萃的柑橘花香太惊艳了', 'https://images.unsplash.com/photo-1495474472287-4d71bcdd2085?w=800', '店里烘焙机就在玻璃幕墙后面，咖啡师会耐心讲解冲煮水温与粉水比，周末上午来一杯SOE拿铁特别治愈。', 96, 8),
(3, 5, 1002, '在武康路老洋房体验一盏现点青岚抹茶与桂花糕', 'https://images.unsplash.com/photo-1515823064-d6e0c04616a7?w=800', '庭院绿荫掩映，茶汤细腻绵密，搭配微甜不腻的桂花冻糕，非常适合午后约上好友慢聊。', 74, 5);

INSERT INTO `tb_blog_comments` (`id`, `user_id`, `blog_id`, `parent_id`, `answer_id`, `content`, `liked`) VALUES
(1, 1001, 1, 0, 0, '上周刚用秒杀券去打卡，厚切牛舌真的超级嫩！', 14),
(2, 1002, 1, 0, 0, '请问露台位需要提前几天预约呀？', 6),
(3, 1000, 2, 0, 0, '他们家埃塞日晒豆子也很赞，推荐试试！', 9);

INSERT INTO `tb_follow` (`id`, `user_id`, `follow_user_id`) VALUES
(1, 1001, 1000),
(2, 1002, 1000),
(3, 1000, 1001);

-- Sharded Users belonging to wave_0 (id % 2 == 0): 1000 -> _0, 1002 -> _1
INSERT INTO `tb_user_0` (`id`, `phone`, `password`, `nick_name`, `icon`) VALUES
(1000, '13800138000', 'e10adc3949ba59abbe56e057f20f883e', '潮汐星探官', 'https://api.dicebear.com/9.x/thumbs/svg?seed=wave1000');
INSERT INTO `tb_user_info_0` (`user_id`, `city`, `introduce`, `fans`, `followee`, `gender`, `credits`, `level`) VALUES
(1000, '上海', '资深美食与精品咖啡探店达人，SpotWave 黑金会员', 2, 1, 0, 9600, 8);

INSERT INTO `tb_user_1` (`id`, `phone`, `password`, `nick_name`, `icon`) VALUES
(1002, '13800138002', 'e10adc3949ba59abbe56e057f20f883e', '城市漫游者', 'https://api.dicebear.com/9.x/thumbs/svg?seed=wave1002');
INSERT INTO `tb_user_info_1` (`user_id`, `city`, `introduce`, `fans`, `followee`, `gender`, `credits`, `level`) VALUES
(1002, '杭州', '周末穿梭街巷寻找宝藏茶馆与甜品店', 0, 1, 1, 1800, 2);

-- Phone index entries routed to wave_0.tb_user_phone_0 (HASH_MOD 2 == 0)
INSERT INTO `tb_user_phone_0` (`id`, `phone`, `user_id`) VALUES
(100001, '13800138000', 1000),
(100003, '13800138002', 1002);

-- Sharded Vouchers belonging to wave_0 (id % 2 == 0): 2000 -> _0, 2002 -> _1
INSERT INTO `tb_voucher_0` (`id`, `shop_id`, `title`, `sub_title`, `rules`, `pay_value`, `actual_value`, `type`, `status`) VALUES
(2000, 1, '100元工作日午市代金券', '全场通用 · 免预约', '周一至周五11:00-14:30可用，每次限用1张', 8500, 10000, 0, 1);

INSERT INTO `tb_voucher_1` (`id`, `shop_id`, `title`, `sub_title`, `rules`, `pay_value`, `actual_value`, `type`, `status`) VALUES
(2002, 2, '手冲咖啡双人尝鲜秒杀券', 'VIP3+ 专享限量秒杀', '含任意两杯单品手冲，有效期内随时核销，过期自动退', 2990, 8800, 1, 1);

INSERT INTO `tb_seckill_voucher_1` (`voucher_id`, `stock`, `init_stock`, `allowed_levels`, `min_level`, `begin_time`, `end_time`) VALUES
(2002, 50, 50, '3,4,5,6,7,8,9', 3, '2026-01-01 00:00:00', '2027-12-31 23:59:59');

SET FOREIGN_KEY_CHECKS = 1;
