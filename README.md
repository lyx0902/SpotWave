# SpotWave · 高并发本地生活点评与优惠券秒杀平台

**SpotWave** 是一套采用 Clean-Room 独立工程化实现的企业级高并发本地生活点评与优惠券秒杀平台，完整覆盖 **多级缓存防护、全链路多维限流与前置令牌、分布式锁与防重框架、双库 23 表 ShardingSphere 分库分表、Kafka 异步落库与死信补偿、定时对账与回滚告警闭环、运营增长玩法（Top 买家/到券订阅/开抢前 2 分钟延迟提醒）及 Vue 3 全栈前端**。

---

## 一、系统全景架构（Mermaid）

```mermaid
flowchart TB
    Client["wave-web (Vue 3.5 + Vite 6 + Pinia 3 + Element Plus + json-bigint)"]

    subgraph Core["wave-core-service (Spring Boot 3.5.4 / JDK 17 / Actuator + Prometheus)"]
        Interceptor["双拦截器 (RefreshToken + LoginInterceptor)"]
        Controllers["10 Controllers (User / Shop / ShopType / Voucher / VoucherOrder / Blog / Comments / Follow / Upload / Test)"]
        Services["17 Core Services (多级缓存 / 秒杀引擎 / 分片路由 / 对账补偿 / 回滚告警 / 订阅唤醒 / 运营榜单)"]
        LocalCache["Caffeine 本地缓存 (ShopCache + SeckillVoucherLocalCache 动态 endTime 过期)"]
    end

    subgraph Frameworks["SpotWave 自研分布式基础设施 (7 大框架模块)"]
        IdGen["wave-id-generator-framework (Redis Lua + 64位 Snowflake)"]
        RateLimit["wave-redis-rate-limit-framework (滑动窗口 / 令牌桶 / 前置资格令牌 Lua)"]
        Redisson["wave-redisson-framework (4类锁 + LocalLockCache + 防重 + BloomFilter + 分区延迟队列)"]
        MqFw["wave-mq-framework (MessageExtend + 指数退避生产者 + 幂等/手动ACK/DLQ消费者)"]
        Sharding["wave-sharding (ShardingSphere 5.3.2 + SnakeYAML 1.33 兼容补丁)"]
    end

    subgraph Infra["存储与消息中间件"]
        Redis[("Redis Cluster / Standalone (spotwave:* + Lua + GEO + BitMap + HLL + ZSet)")]
        Kafka[("Apache Kafka (seckill-order / cache-invalidate / *.dlq)")]
        DB0[("MySQL wave_0 (23张物理表)")]
        DB1[("MySQL wave_1 (23张物理表)")]
    end

    Client -->|HTTP + Authorization| Interceptor --> Controllers --> Services
    Services --> LocalCache
    Services --> IdGen & RateLimit & Redisson & MqFw & Sharding
    IdGen & RateLimit & Redisson --> Redis
    MqFw --> Kafka
    Kafka -->|异步消费 / 失效广播 / DLQ| Services
    Sharding --> DB0 & DB1
```

---

## 二、高并发秒杀与数据一致性闭环（Mermaid 时序图）

```mermaid
sequenceDiagram
    autonumber
    participant U as 用户 (wave-web)
    participant API as VoucherOrderController
    participant RL as RateLimit + AccessToken (Lua)
    participant LC as Caffeine 本地缓存
    participant R as Redis (seckillVoucher.lua)
    participant K as Kafka (spotwave-seckill-order)
    participant C as SeckillOrderConsumer
    participant DB as ShardingSphere (wave_0 / wave_1)
    participant REC as ReconciliationTaskService

    U->>API: POST /voucher-order/token/{voucherId}
    API->>RL: 校验多维限流(VIP配额) + 会员等级 + 签发前置资格令牌
    RL-->>U: 返回一次性 accessToken

    U->>API: POST /voucher-order/seckill (携带 accessToken)
    API->>RL: 核销 accessToken (seckill_access_token.lua)
    API->>LC: 读取秒杀券元数据 (Caffeine -> Redis -> DB)
    API->>R: 执行 seckillVoucher.lua (TIME窗/状态/库存/一人一单/INCRBY -1/写入 traceLog Hash)
    R-->>API: 返回 {0, beforeQty, afterQty}
    API->>R: 写入订单轮询态 PROCESSING
    API->>K: 同步发送 MessageExtend<SeckillOrderMessage> (acks=all, 指数退避重试)
    API-->>U: 返回 64位 Snowflake orderId (前端弹出“抢购处理中”轮询弹窗)

    alt Kafka 发送成功 -> 异步消费落库
        K->>C: 推送消息 (基于 messageId 幂等去重 + 手动 ACK)
        C->>DB: 事务扣减 DB 库存 + 写 tb_voucher_order + 写 tb_voucher_order_router + 写 tb_voucher_reconcile_log
        C->>R: 更新轮询态 CONFIRMED + 更新店铺每日 Top 买家 ZSet
        U->>API: 轮询 GET /voucher-order/result/{orderId}
        API-->>U: 返回 CONFIRMED（仅此时弹窗提示“抢购成功”）
    else Kafka 发送失败 / 消费重试耗尽入 DLQ
        C->>R: 执行 seckillVoucherRollBack.lua (失效库存缓存 + 移除一人一单 + 补写回滚 traceLog)
        opt Redis 回滚亦失败
            C->>DB: 写入广播表 tb_rollback_failure_log
            C->>C: 触发 RollbackAlertService + Prometheus 告警指标
        end
    end

    loop 周期对账闭环 (ReconciliationTaskService)
        REC->>R: 扫描 spotwave:seckill:trace:log:{voucherId}
        REC->>DB: 核对 tb_voucher_order 与 tb_voucher_reconcile_log
        REC->>R: 发现单边账/漏单/取消未回补 -> 自动执行回滚补偿并更新对账状态
    end
```

---

## 三、技术栈与精确版本矩阵

| 层级 | 组件 | 版本 | 说明 |
| :--- | :--- | :--- | :--- |
| 运行时 | JDK | `17` | Maven `release=17` 编译目标 |
| 后端框架 | Spring Boot | `3.5.4` | Web / Validation / AOP / Scheduling / Actuator |
| ORM | MyBatis-Plus | `3.5.7` | `mybatis-plus-spring-boot3-starter` |
| 缓存与锁 | Redisson / Caffeine | `3.52.0` / Boot 托管 | 4 类分布式锁、防重、布隆过滤器、分区延迟队列 |
| 消息队列 | Spring Kafka | Boot 托管 | `acks=all`、幂等生产、手动 ACK、`messageId` 去重、DLQ |
| 分库分表 | ShardingSphere-JDBC | `5.3.2` | 显式锁定 `snakeyaml: 1.33` + `wave-sharding` 兼容补丁 |
| 工具与文档 | Hutool / Fastjson2 / Knife4j | `5.8.25` / `2.0.9` / `4.3.0` | 严格统一使用 Fastjson2，禁用 1.x |
| 监控指标 | Actuator + Micrometer Prometheus | Boot 托管 | `/actuator/prometheus` 暴露回滚与对账自定义指标 |
| 前端工程 | Vue / Vite / Router / Pinia / Element Plus / Axios / json-bigint | `3.5+` / `6` / `4.5+` / `3` / `2.9+` / `1.8+` / `1.0` | 无损解析 64 位 Snowflake `Long` ID |

---

## 四、多模块工程结构

```text
spot-wave
├── docs/                                  # M1-M6 分阶段工程实施计划
├── sql/                                   # 双库建表与测试数据（每库 23 张物理表）
│   ├── 1_create_database.sql
│   ├── wave_0.sql
│   └── wave_1.sql
├── wave-common/                           # 统一响应、枚举、异常体系、全局异常处理、工具常量
├── wave-parameter/                        # 全部业务 DTO 与 VO
├── wave-sharding/                         # ShardingSphere 封装、SnakeYAML 兼容补丁与路由计算器
├── wave-id-generator-framework/           # Redis Lua (workAndDataCenterId.lua) + Snowflake 自动装配
├── wave-redis-tool-framework/
│   ├── wave-redis-common-framework/       # Fastjson2 Redis 序列化与基础自动装配
│   ├── wave-redis-framework/              # RedisKeyManage (spotwave:)、RedisKeyBuild、RedisCache
│   └── wave-redis-rate-limit-framework/   # 滑动窗口/令牌桶/前置令牌 Lua、VIP 配额、黑白名单、动态阈值与惩罚策略
├── wave-redisson-framework/
│   ├── wave-redisson-service-framework/
│   │   ├── wave-redisson-common-framework/# LocalLockCache、SpEL 锁 Key 解析、锁工厂
│   │   ├── wave-service-lock-framework/   # @ServiceLock + ServiceLockTool (4 类锁 + 超时策略)
│   │   ├── wave-repeat-execute-limit-framework/ # @RepeatExecuteLimit 分布式防重切面
│   │   └── wave-bloom-filter-framework/   # 多业务布隆过滤器注册中心与工厂
│   └── wave-service-delay-queue-framework/# IsolationRegionSelector 分区隔离 Redisson 延迟队列
├── wave-mq-framework/
│   ├── wave-mq-common-framework/          # MessageExtend 统一消息信封与 Fastjson2 编解码
│   ├── wave-mq-producer-framework/        # AbstractProducerHandler (确认回调 + 指数退避重试)
│   └── wave-mq-consumer-framework/        # AbstractConsumerHandler (手动 ACK + messageId 去重 + DLQ)
├── wave-core-service/                     # 10 Controllers + 17 Core Services + 3 启动初始化器 + Lua 脚本
└── wave-web/                              # Vue 3 + Vite 6 前端（10 个核心业务页面）
```

---

## 五、双库 23 表分库分表路由说明

每座物理库（`wave_0`、`wave_1`，字符集 `utf8mb4`）均包含 **7 张广播表 + 8 组逻辑分片表（每组 `_0` / `_1` 共 16 张物理表）= 23 张物理表**。

### 5.1 7 张广播表
`tb_shop`、`tb_shop_type`、`tb_blog`、`tb_blog_comments`、`tb_follow`、`tb_sign`、`tb_rollback_failure_log`

### 5.2 8 组逻辑分片表路由规则
| 逻辑表 | 分库键 & 算法 | 分表键 & 算法 | 设计目的 |
| :--- | :--- | :--- | :--- |
| `tb_user` | `id` (`MOD 2`) | `id` (`id.intdiv(2) % 2`) | 均匀打散 4 分片，避免库表同余热点 |
| `tb_user_info` | `user_id` (`MOD 2`) | `user_id` (`user_id.intdiv(2) % 2`) | 与用户主表同分片，含会员等级 `level (0-9)` |
| `tb_user_phone` | `phone` (`HASH_MOD 2`) | `phone` (`HASH_MOD 2`) | 手机号登录索引表，解决非分片键查用户 |
| `tb_voucher` | `id` (`MOD 2`) | `id` (`id.intdiv(2) % 2`) | 优惠券主表水平拆分 |
| `tb_seckill_voucher` | `voucher_id` (`MOD 2`) | `voucher_id` (`voucher_id.intdiv(2) % 2`) | 与券主表同分片，含 `init_stock`/`allowed_levels`/`min_level` |
| `tb_voucher_order` | `user_id` (`MOD 2`) | `voucher_id` (`MOD 2`) | 按用户查单直达单库，高并发单券写入跨表分散 |
| `tb_voucher_order_router` | `order_id` (`HASH_MOD 2`) | `order_id` (`HASH_MOD 2`) | `order_id -> (user_id, voucher_id)` 映射，支持仅凭订单号精准查单 |
| `tb_voucher_reconcile_log` | `order_id` (`HASH_MOD 2`) | `order_id` (`HASH_MOD 2`) | 全链路库存对账流水审计表 |

---

## 六、本地启动与验证步骤

### 6.1 环境前置依赖
- **JDK 17+**、**Maven 3.9+**、**Node.js 20+**
- **MySQL 8.0+**（端口 `3306`）、**Redis 7.0+**（端口 `6379`）、**Apache Kafka 3.x**（端口 `9092`）

### 6.2 初始化双分片数据库
按顺序执行以下 3 份 SQL 脚本（内含按分片算法精确落位的测试商户、用户与普通/秒杀/售罄券）：
```bash
mysql -u root -p < sql/1_create_database.sql
mysql -u root -p < sql/wave_0.sql
mysql -u root -p < sql/wave_1.sql
```
> 内置测试账号：`13800138000`（VIP8 黑金会员）、`13800138001`（VIP5）、`13800138002`（VIP2）、`13800138003`（VIP0），默认密码均为 `123456`，亦支持短信验证码一键登录。

### 6.3 后端编译测试与启动
```bash
# 运行全部 21 个 Maven 模块编译与单元测试
mvn test

# 启动核心业务服务（默认监听 http://127.0.0.1:8081）
# 可通过环境变量覆写：SPOTWAVE_DB_PASSWORD / SPOTWAVE_REDIS_HOST / SPOTWAVE_KAFKA_SERVERS
mvn -pl wave-core-service spring-boot:run
```
- 接口文档（Knife4j）：`http://127.0.0.1:8081/doc.html`
- 健康检查与 Prometheus 指标：`http://127.0.0.1:8081/actuator/health`、`http://127.0.0.1:8081/actuator/prometheus`

### 6.4 前端构建与开发启动
```bash
cd wave-web
npm install
npm run build   # 生产构建验证
npm run dev     # 启动开发服务器（http://127.0.0.1:5173，已自动代理 /api -> 8081）
```

### 6.5 核心链路快速验证清单
1. **探针与分片诊断**：`GET /test/ping`、`GET /test/shard-route?userId=1000&voucherId=2001`
2. **多级缓存与 GEO 附近检索**：访问 `/shopList` 切换“附近距离 (GEO)”，点击商户详情观察 Caffeine + BloomFilter + Redis 逻辑过期命中
3. **高并发秒杀轮询闭环**：登录 `13800138000` 后进入「潮汐炙烤屋」（`/shopDetail/1`），点击“立即抢购”触发前置令牌 → Lua 原子扣减 → Kafka 异步落库 → 前端“抢购处理中”弹窗轮询至 `CONFIRMED`
4. **取消订单与到券提醒唤醒**：在「星屿豚骨拉面」（`/shopDetail/3`）对售罄券点击“到券提醒”订阅；在「个人中心」（`/InfoHtml`）取消订单或调用 `PUT /voucher/stock` 补库，观察订阅队列自动唤醒通知
5. **定时对账与回滚审计**：调用 `POST /voucher-order/reconcile/run` 与 `POST /voucher-order/reconcile/logs` 查看 Redis `traceLog` 与分片对账流水核对结果
