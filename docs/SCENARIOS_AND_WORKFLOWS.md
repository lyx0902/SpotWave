# SpotWave 应用场景与核心功能工作流指南

本文档系统梳理 **SpotWave** 高并发本地生活点评与优惠券秒杀平台的 **全局架构、8 个基础设施容器职责、6 大核心业务场景的端到端工作流**，以及关键接口、分片路由、Redis 键与源码入口，便于研发联调、架构评审与系统演进。

---

## 一、系统全景架构与容器分工

SpotWave 由 **宿主机应用层**（Vue 3 前端 `:5173` / 构建预览 `:15173` + Spring Boot 后端 `:8081`）与 **8 个 Docker 基础设施容器** 组成：

```mermaid
flowchart LR
    Browser["浏览器 (5173 / 15173)"] --> OpenResty["spotwave-openresty (:8080 L0缓存+前置限流)"]
    OpenResty --> Core["wave-core-service (:8081 Spring Boot + Caffeine L1)"]
    Browser -. "开发代理 /api" .-> Core

    Core --> Redis["spotwave-redis (:6379 缓存/Lua/锁/延迟队列/AI记忆)"]
    Core --> MySQL["spotwave-mysql (:13306 wave_0 & wave_1)"]
    Core --> Kafka["spotwave-kafka (:9092 KRaft 异步总线)"]
    Core --> ES["spotwave-elasticsearch (:9200 IK分词+GEO)"]

    MySQL -- "ROW Binlog" --> Canal["spotwave-canal (:11111)"]
    Canal --> Kafka
    Kafka --> Core

    Prom["spotwave-prometheus (:9090)"] -- "定时抓取 /actuator/prometheus" --> Core
    Grafana["spotwave-grafana (:3000)"] --> Prom
```

### 8 个核心容器职责速查

| 容器名 | 宿主机端口 | 架构分层 | 在 SpotWave 中的核心职责 |
| :--- | :---: | :--- | :--- |
| `spotwave-openresty` | `8080` | 边缘网关 | L0 共享字典缓存（`GET /shop/{id}`、`resty.lock` 防击穿）、秒杀前置令牌桶、隔离内部管理端点、支持 `POST /internal/cache/evict` 主动驱逐 |
| `spotwave-mysql` | `13306` | 分片主库 | 承载双库 `wave_0` / `wave_1` 共 46 张物理表（7 张广播表 + 8 组逻辑分片表），开启 `ROW` + `GTID` Binlog 供 Canal 订阅 |
| `spotwave-redis` | `6379` | 内存引擎 | L2 缓存、布隆过滤器、秒杀/回滚 Lua 原子脚本、多维限流与资格令牌、Redisson 锁与分片延迟队列、GEO/ZSet/BitMap/HLL、AI 记忆与 RAG 向量 |
| `spotwave-kafka` | `9092` | 消息总线 | 秒杀异步下单削峰与 DLQ、多节点 L1 缓存失效广播、Canal Binlog 变更中转、MySQL → ES 准实时同步 |
| `spotwave-canal` | `11111` | 增量捕获 | 伪装从库监听 `wave_0.tb_shop` 与券表 Binlog 投递至 Kafka，实现写库与 L0/L1/L2 缓存刷新彻底解耦 |
| `spotwave-elasticsearch` | `9200` | 混合检索 | 维护 `spotwave_shop` 与 `spotwave_blog` 索引，支持 IK 中文分词 + `geo_distance` + `function_score` 综合排序 |
| `spotwave-prometheus` | `9090` | 指标采集 | 每 15s 抓取后端 `/actuator/prometheus`、OpenResty、Canal 指标并评估 4 条内置告警规则 |
| `spotwave-grafana` | `3000` | 监控大盘 | 自动加载预置面板 `spotwave-overview.json`，实时展示秒杀分布、缓存层级命中、Kafka 延迟、对账与 AI 调用趋势 |

---

## 二、六大核心应用场景与功能工作流

### 场景 1：高并发限时秒杀、支付状态机与 15 分钟自动关单

- **典型用户路径**：首页「限时秒杀精选」专区 → 商户详情页 `/shopDetail/:id` 点击「立即抢购」 → 弹窗轮询确认 → 个人中心 `/InfoHtml` 完成模拟支付、取消订单或申请退款。
- **核心架构目标**：防超卖、一人一单、高并发削峰、支付与关单零并发冲突、异常自动回滚与对账自愈。

```mermaid
sequenceDiagram
    participant U as "浏览器 (Vue 3)"
    participant GW as "OpenResty (:8080)"
    participant API as "Core Service (:8081)"
    participant R as "Redis (Lua / 延迟队列)"
    participant MQ as "Kafka"
    participant DB as "MySQL (wave_0 / wave_1)"

    U->>GW: "1. 申请资格令牌 POST /voucher-order/token/{voucherId}"
    GW->>API: "seckill_token_bucket.lua 边缘放行"
    API->>R: "校验时间窗与会员等级 + seckill_access_token.lua"
    R-->>U: "签发短期 accessToken"

    U->>GW: "2. 提交秒杀 POST /voucher-order/seckill"
    GW->>API: "多维限流 + 校验并消耗 accessToken"
    API->>R: "seckillVoucher.lua (Redis TIME校验 + 原子扣库存 + 一人一单 + 记traceLog)"
    API->>MQ: "同步发送 spotwave-seckill-order (64位 Snowflake 订单号)"
    API-->>U: "立即返回 String 订单号，前端递归 setTimeout 轮询 /result/{orderId}"

    MQ->>API: "3. 消费者按 messageId 幂等落库"
    API->>DB: "写 tb_voucher_order (active_guard) + 路由表 + 对账流水"
    API->>R: "事务提交后投递 15 分钟延迟关单任务 + 累加店铺日榜 Top 买家"

    U->>API: "4. 支付回调(HMAC验签+Nonce) / 取消 / 退款 / 超时自动关单"
    API->>DB: "MySQL CAS 条件更新状态机 (UNPAID -> PAID/CANCELLED/TIMEOUT_CLOSED/REFUNDED)"
    Note over API,R: "关单/取消/退款/落库失败均触发 seckillVoucherRollBack.lua 回补库存并释放一人一单资格"
```

- **工作流关键机制**：
  1. **前置多维保护**：OpenResty 边缘令牌桶 → 后端多维限流（`rateLimitSliding.lua` / `tokenBucket.lua`，支持 VIP 配额提升与 USER/IP 渐进黑名单）→ 前置资格令牌（`seckill_access_token.lua`），阻挡无效流量进入扣减热路径。
  2. **原子扣减与防超卖**：[seckillVoucher.lua](../wave-core-service/src/main/resources/lua/seckillVoucher.lua) 单次往返完成时间窗校验、库存检查、`SISMEMBER` 一人一单拦截、`INCRBY -1`、`SADD` 及写入 `traceLog` Hash（记录 `orderId / traceId / beforeQty / changeQty / afterQty`）。
  3. **分库分表与精确查单**：订单表按 `user_id % 2` 分库、按 `voucher_id % 2` 分表；同步写按 `order_id` 分片的路由表 `tb_voucher_order_router`，支持仅凭订单号精准定位分片；通过可空生成列 `active_guard` 保证同人同券仅允许一笔有效订单（状态 1/2/6），同时允许多条取消、超时、退款历史。
  4. **状态机 CAS 与双保险关单**：状态流转全部携带 `WHERE id=? AND user_id=? AND voucher_id=? AND status=?` 防支付与关单并发冲突；15 分钟超时关单由 **Redisson 分片延迟队列 + `OrderTimeoutRecovery` 定时游标扫表** 双重保障。
  5. **回滚与对账兜底**：Kafka 消费失败经重试转入 DLQ 触发 [seckillVoucherRollBack.lua](../wave-core-service/src/main/resources/lua/seckillVoucherRollBack.lua)（按 `:cancel` 墓碑防重复回补）；若回滚失败则以独立事务落盘 `tb_rollback_failure_log` 并告警；`ReconciliationTaskService` 周期比对 Redis `traceLog` 与数据库流水，自动修复单边账、漏单与脑裂。

---

### 场景 2：售罄「到券提醒」订阅与开抢前 2 分钟预通知

- **典型用户路径**：售罄秒杀券（如券 `2003`）点击「到券提醒」 → 个人中心「我的到券提醒」查看/取消；商家补库或他人取消/超时关单释放库存后自动触达候补用户。

```mermaid
flowchart LR
    SoldOut["秒杀券库存为 0"] --> Sub["用户点击 到券提醒"]
    Sub --> Queue["写入 Redis ZSet 排队队列 + 用户订阅集合"]
    Restock["商家补库 / 订单取消 / 退款 / 15分钟超时关单"] --> Commit["数据库事务 afterCommit"]
    Commit --> Wake["AutoIssueVoucherService 唤醒队列"]
    Wake --> Dedup["ZREM > 0 原子去重防并发重发"]
    Dedup --> Notify["更新订阅状态为已通知并写入站内通知流"]

    Publish["商家发布新秒杀券"] --> Delay["投递分片 Redisson 延迟队列 (beginTime - 120s)"]
    Delay --> Filter["筛选 VIP 门槛用户 + 店铺每日 Top 买家"]
    Filter --> Cap["去重键 + 每日频控校验后定向推送"]
```

- **核心实现**：[AutoIssueVoucherService.java](../wave-core-service/src/main/java/com/spotwave/core/service/AutoIssueVoucherService.java)、[SeckillReminderConsumerTask.java](../wave-core-service/src/main/java/com/spotwave/core/delay/SeckillReminderConsumerTask.java)、[ShopTopBuyerService.java](../wave-core-service/src/main/java/com/spotwave/core/service/ShopTopBuyerService.java)。

---

### 场景 3：热点商户浏览、L0/L1/L2 多级缓存与 Binlog 异步刷新

- **典型用户路径**：首页类目导航 → 商户列表 `/shopList` → 商户详情 `/shopDetail/:id` 高频只读访问，同时抵御恶意随机 ID 穿透与热点 Key 失效击穿。

```mermaid
flowchart TD
    Req["GET /shop/{id}"] --> L0{"OpenResty L0 共享字典"}
    L0 -- "命中" --> Ret0["直接返回 (< 2ms)"]
    L0 -- "未命中 (resty.lock 单飞回源)" --> L1{"JVM Caffeine L1"}
    L1 -- "命中" --> Ret1["回填 L0 并返回"]
    L1 -- "未命中" --> Bloom{"Redisson 布隆过滤器"}
    Bloom -- "不存在" --> Reject["直接拦截返回 SHOP_NOT_EXIST (2001)"]
    Bloom -- "可能存在" --> L2{"Redis L2 / 空值缓存"}
    L2 -- "未过期命中" --> Ret2["回填 L1 & L0 返回"]
    L2 -- "逻辑过期" --> Async["先返旧值 + 分布式锁异步重建"]
    L2 -- "未命中" --> DCL["Redisson 锁内双检 + 回源 MySQL 写入缓存或空值"]

    Write["商家更新商户/券 MySQL"] --> Binlog["Canal 监听 Binlog -> Kafka"]
    Binlog --> Sync["CanalBinlogConsumer (重试 + DLQ 可重放)"]
    Sync --> Evict["刷新 Redis/Bloom/GEO + 广播清多节点 L1 + POST 驱逐 OpenResty L0"]
```

- **核心实现**：[shop_cache.lua](../docker/openresty/lua/shop_cache.lua)、[ShopService.java](../wave-core-service/src/main/java/com/spotwave/core/service/ShopService.java)、[CanalBinlogConsumer.java](../wave-core-service/src/main/java/com/spotwave/core/canal/CanalBinlogConsumer.java)、[CacheInvalidateConsumer.java](../wave-core-service/src/main/java/com/spotwave/core/mq/consumer/CacheInvalidateConsumer.java)。

---

### 场景 4：中文分词 + GEO 距离 + 热度评分混合搜索

- **典型用户路径**：首页顶部搜索框或商户列表页输入关键词（如「炙烤」「咖啡」「茶馆」），按距离、评分与销量综合发现附近好店。
- **核心工作流**：
  1. **启动初始化与准实时同步**：[SearchIndexBootstrapInit.java](../wave-core-service/src/main/java/com/spotwave/core/init/SearchIndexBootstrapInit.java) 在启动时确保 IK 分词与 `geo_point` 索引映射就绪；商户更新、发布探店、点赞与评论均在数据库事务 `afterCommit` 发送 `spotwave-search-sync` Kafka 消息增量更新 ES（同步失败抛异常走重试与 DLQ）；管理员可通过 `POST /search/admin/rebuild`（需 `ADMIN` 角色）先删后建全量重建。
  2. **混合打分 DSL**：[SearchQueryDslBuilder.java](../wave-core-service/src/main/java/com/spotwave/core/search/SearchQueryDslBuilder.java) 组合 IK 分词多字段匹配、类目/人均价格过滤、`geo_distance` 半径过滤及 `function_score`（距离高斯衰减 × 商户评分 × 销量 `log2p` 消除零分陷阱），同时约束 `from + size <= 10000`。
  3. **无感降级**：若 ES 暂不可用，[SpotWaveSearchService.java](../wave-core-service/src/main/java/com/spotwave/core/search/SpotWaveSearchService.java) 自动降级为 MySQL 查询并按 Haversine 距离与评分/热度在内存排序返回。

---

### 场景 5：探店社区、粉丝 Feed 流、多标签页认证与增长工具

- **典型用户路径**：登录/注册 `/login` `/register` → 发探店图集 `/blogEdit` → 浏览详情/点赞/评论 `/blogDetail/:id` → 关注博主 `/InfoOther/:id` → 个人中心刷关注动态、每日签到 `/InfoHtml`。
- **核心工作流**：
  1. **认证、RBAC 与多标签页同步**：
     - 手机号通过 `tb_user_phone`（按手机号 `HASH_MOD 2` 分片）定位用户 ID；密码登录采用 BCrypt（历史 MD5 首次登录惰性升级）；短信验证码带 60 秒冷却与 IP 限流，默认关闭明文回显。
     - 双拦截器串联：`RefreshTokenInterceptor` 刷新活跃 Token TTL 并写入 `UserHolder`，`LoginInterceptor` 校验登录态与 `@RequireRole`（如管理接口仅限 `ADMIN`）。
     - 前端 `main.js` 监听 `storage` / `pageshow`，任意标签页退出或切号时其余标签页立即隐藏内容并重载，杜绝跨账号视图残留。
  2. **探店笔记与粉丝 Feed 流**：
     - 图片上传经登录校验、10MB 限制、文件魔数校验与用户归属目录隔离（防路径穿越）。
     - 发布笔记后在 `afterCommit` 推模式写入所有粉丝的 Redis ZSet 收件箱（`spotwave:feed:{followerId}`）；粉丝拉取采用时间戳 + 同毫秒偏移累加游标分页，避免同毫秒死循环。
     - 点赞通过分布式锁防并发重复加减，用 ZSet 维护「最早点赞 Top 榜」；共同关注基于 Redis Set 交集，缓存冷缺失时惰性从 DB 回填。
  3. **本地生活统计数据结构**：
     - **Redis GEO**：按类目与全类目（`typeId=0`）索引商户坐标，支持附近距离排序；
     - **Redis BitMap**：按用户+月份记录每日签到，通过位运算 `O(log N)` 计算当月连续签到天数；
     - **Redis HyperLogLog**：低内存统计每日独立访客 UV。

---

### 场景 6：SpotWave AI 智能本地生活助手（RAG + Function Calling + 隐私隔离）

- **典型用户路径**：全站右下角悬浮「AI 本地助手」自然语言对话（推荐附近好店、查当前可抢秒杀券、查本人订单与到券提醒订阅、多轮追问并点击卡片直达 `/shopDetail/:id`）。

```mermaid
flowchart TD
    Ask["用户提问 POST /ai/chat/stream (UTF-8 NDJSON)"] --> Auth{"身份与令牌校验"}
    Auth -- "携带过期/已退出令牌" --> Err401["立即返回 HTTP 401 (不降级为访客)"]
    Auth -- "已登录 userId / 访客 HttpSession UUID" --> RL["限流 (已登录按 USER / 访客按 IP)"]
    RL --> Mem["加载隔离后的 Redis 多轮记忆 (120min TTL)"]
    Mem --> RAG["优质探店笔记 RAG 向量检索 + 预算上限提取"]
    RAG --> Isolate["将不可信笔记封装至 user 轮 retrieved_blog_snippets 标签"]
    Isolate --> LLM{"OpenAI 兼容流式调用 (总预算 <= 50s)"}
    LLM -- "工具调用 (最多 3 轮)" --> Tools["search_nearby_top_shops / query_available_seckill_vouchers / query_user_orders_and_subscriptions"]
    Tools --> LLM
    LLM -- "个人追问跳过工具" --> Fresh["服务端清草稿 + 强制实时查当前用户工具 + 终轮汇总"]
    LLM -- "无密钥 / 401 / 429 / 超时 / 断流" --> Fallback["本地检索生成完整答案覆盖残稿 + 记录 fallbackReason"]
    LLM -- "远程成功" --> Done["流式推送 done 事件 + 写 Redis 记忆 + AOP 审计与 Micrometer 埋点"]
    Fresh --> Done
    Fallback --> Done
```

- **核心工程与安全治理**：
  1. **最小化脱敏与严格隔离**：个人查询工具只绑定服务端 `UserHolder` 的 `userId`，仅向外部模型传递去标识化的 `{voucherId, statusDesc}`（不传雪花订单号、用户 ID、支付明细），且对到券提醒严格只读；未登录访客按 `HttpSession` 随机 UUID（`guestScope`）隔离对话记忆，同 IP 不同访客互不可见；历史读取/清空接口强校验登录态。
  2. **多轮个人追问保鲜**：当已登录用户在已有历史的会话中追问个人订单/订阅状态且模型跳过工具时，服务端自动重置未核验草稿并强制执行实时个人工具查询，防止状态变更后产生陈旧幻觉。
  3. **前端体验隔离**：切号或退出时同步关闭抽屉、清空未发草稿、`abort()` 在途流并按 `userId` 重挂载组件；刷新页面自动恢复 Redis 历史与真实模型来源标识（如 `deepseek · deepseek-flash`）。
  4. **可观测闭环**：[AiAuditAspect.java](../wave-ai/src/main/java/com/spotwave/ai/audit/AiAuditAspect.java) 区分 `success / local / fallback / error` 四类结果，同步写入 `spotwave_ai_request_total`、`spotwave_ai_latency_seconds` 与内存审计队列（仅 `ADMIN` 可查 `GET /ai/audit/recent`）。

---

## 三、核心数据分片与 Redis 键命名速查

### 分库分表路由（ShardingSphere-JDBC 5.3.2）

| 逻辑表 | 分库规则（`wave_0` / `wave_1`） | 分表规则（`_0` / `_1`） | 设计目的 |
| :--- | :--- | :--- | :--- |
| `tb_user` / `tb_user_info` | `id % 2` / `user_id % 2` | `(id / 2) % 2` | 用户与会员等级同分片绑定 |
| `tb_user_phone` | `HASH_MOD(phone, 2)` | `HASH_MOD(phone, 2)` | 登录索引表，解决按手机号免广播查用户 |
| `tb_voucher` / `tb_seckill_voucher` | `id % 2` / `voucher_id % 2` | `(id / 2) % 2` | 券基础信息与秒杀库存同分片 |
| `tb_voucher_order` | `user_id % 2` | `voucher_id % 2` | 高频查本人订单单库路由，配合 `active_guard` 防并发重单 |
| `tb_voucher_order_router` | `HASH_MOD(order_id, 2)` | `HASH_MOD(order_id, 2)` | `order_id -> (user_id, voucher_id)` 映射，实现仅凭订单号精准查单 |
| `tb_voucher_reconcile_log` | `HASH_MOD(order_id, 2)` | `HASH_MOD(order_id, 2)` | 按订单号追踪库存扣减、回补与对账修复流水 |
| 7 张广播表 | 双库全量同步 | 无分表 | `tb_shop`、`tb_shop_type`、`tb_blog`、`tb_blog_comments`、`tb_follow`、`tb_sign`、`tb_rollback_failure_log` |

### 核心 Redis Key 命名空间（统一前缀 `spotwave:`）

- **认证与统计**：`spotwave:login:token:{token}`、`spotwave:login:code:{phone}`、`spotwave:sign:{userId}:{yyyyMM}`、`spotwave:uv:daily:{yyyyMMdd}`
- **商户与社区**：`spotwave:cache:shop:{id}`、`spotwave:cache:shop:null:{id}`、`spotwave:shop:geo:{typeId}`、`spotwave:blog:liked:{blogId}`、`spotwave:follow:{userId}`、`spotwave:feed:{userId}`
- **秒杀与一致性**：`spotwave:seckill:stock:{voucherId}`、`spotwave:seckill:order:users:{voucherId}`、`spotwave:seckill:trace:log:{voucherId}`、`spotwave:seckill:order:status:{userId}:{orderId}`、`spotwave:seckill:access:token:{voucherId}:{userId}`
- **运营与 AI**：`spotwave:ops:shop:top_buyer:{shopId}:{yyyyMMdd}`、`spotwave:ops:voucher:subscribe:users:{voucherId}`、`spotwave:ops:voucher:user_subs:{userId}`、`spotwave:ai:memory:{userKey}:{sessionId}`、`spotwave:ai:rag:blogs`

---

## 四、可观测性与压测验证入口

- **实时健康检查**：仓库根目录执行 `./docker/healthcheck.ps1`（覆盖 8 容器、OpenResty Lua/上游、Canal 订阅、后端健康与 Prometheus 端点）。
- **监控大盘与告警**：Grafana `http://localhost:3000`（`admin / spotwave`）、Prometheus `http://localhost:9090/alerts`。
- **高并发压测与实库对账**：详见 [benchmark/REPORT.md](../benchmark/REPORT.md)，内置 5,000+ 分片用户生成脚本、k6 / JMeter 四大压测场景与实库一致校验器 [verify_consistency.py](../benchmark/scripts/verify_consistency.py)（支持 `--live` 直连 Redis + 双库 MySQL 核验零超卖、零重单、零未修复异常）。
- **历次演进与实测证据**：详见 [docs/IMPROVE.md](./IMPROVE.md) 与 [docs/AUDIT_AND_IMPROVEMENT_PLAN.md](./AUDIT_AND_IMPROVEMENT_PLAN.md)。
