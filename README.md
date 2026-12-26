# SpotWave · 高并发本地生活点评与优惠券秒杀平台

**SpotWave** 是一套采用 Clean-Room 独立工程化实现的企业级高并发本地生活点评与优惠券秒杀平台。系统以 `v1.0.0-baseline` 全栈分布式基线为基础，完整叠加 **U1–U6 六大架构升级**：涵盖 **OpenResty L0 边缘缓存/令牌桶、Canal Binlog 异步缓存同步、多级缓存防护、全链路多维限流与前置资格令牌、分布式锁与防重框架、双库 23 表 ShardingSphere 分库分表、订单支付状态机 + MySQL CAS + 15 分钟延迟自动关单、Kafka 异步落库与死信补偿、定时对账与回滚告警闭环、Elasticsearch 8 IK + GEO 混合搜索、Docker Compose 一键部署与 Prometheus/Grafana 全链路可观测性、k6/JMeter 高并发压测与一致性校验套件，以及 `wave-ai`（探店笔记 RAG + Function Calling + Redis 多轮记忆）智能本地生活助手**。

---

## 一、系统全景架构（含 U1–U6 升级）

```mermaid
flowchart TB
    Client["wave-web (Vue 3.5 + Vite 6 + Pinia 3 + Element Plus + json-bigint + 悬浮 AI 助手)"]
    Edge["OpenResty + Lua 边缘网关 (U4: L0 ngx.shared 商户缓存 + 秒杀前置令牌桶)"]

    subgraph Core["wave-core-service (Spring Boot 3.5.4 / JDK 17 / Actuator + Micrometer)"]
        Interceptor["双拦截器 (RefreshToken + LoginInterceptor)"]
        Controllers["12 Controllers (含 SearchController U5 / AiAssistantController U6 / 支付与退款接口 U2)"]
        Services["Core Services (多级缓存 / 秒杀引擎 / 支付状态机 CAS / 分片路由 / 对账补偿 / 运营榜单 / 订阅唤醒)"]
        LocalCache["Caffeine L1 本地缓存 (ShopCache + SeckillVoucherLocalCache 动态 endTime 过期)"]
    end

    subgraph Frameworks["SpotWave 自研分布式基础设施与 AI 模块 (9 大核心模块)"]
        IdGen["wave-id-generator-framework (Redis Lua + 64位 Snowflake)"]
        RateLimit["wave-redis-rate-limit-framework (滑动窗口 / 令牌桶 / 前置资格令牌 Lua)"]
        Redisson["wave-redisson-framework (4类锁 + LocalLockCache + 防重 + BloomFilter + 分区延迟队列)"]
        MqFw["wave-mq-framework (MessageExtend + 指数退避生产者 + 幂等/手动ACK/DLQ消费者)"]
        Sharding["wave-sharding (ShardingSphere 5.3.2 + SnakeYAML 1.33 兼容补丁)"]
        WaveAi["wave-ai (U6: OpenAI兼容客户端 DeepSeek/Qwen/Gemini + 探店RAG + 3类Tool + Redis记忆 + AOP审计)"]
    end

    subgraph DataInfra["数据、搜索、CDC 与可观测性基础设施 (U1 / U4 / U5)"]
        Redis[("Redis 7 (spotwave:* + Lua + GEO + BitMap + HLL + ZSet + RAG向量 + 对话记忆)")]
        Kafka[("Apache Kafka KRaft (seckill-order / cache-invalidate / canal-binlog / search-sync / *.dlq)")]
        DB0[("MySQL wave_0 (23张物理表 + ROW Binlog)")]
        DB1[("MySQL wave_1 (23张物理表 + ROW Binlog)")]
        Canal["Canal Server (U4: Binlog CDC 监听 tb_shop / tb_seckill_voucher)"]
        ES[("Elasticsearch 8 + IK (U5: spotwave_shop / spotwave_blog 全文 + GEO 打分)")]
        Obs["Prometheus + Grafana (U1: spotwave-overview 看板与 8 类核心指标)"]
    end

    Client -->|HTTP + Authorization| Edge --> Interceptor --> Controllers --> Services
    Services --> LocalCache
    Services --> IdGen & RateLimit & Redisson & MqFw & Sharding & WaveAi
    IdGen & RateLimit & Redisson & WaveAi --> Redis
    MqFw --> Kafka
    Kafka -->|下单落库 / 失效广播 / Canal同步 / ES增量 / DLQ| Services
    Sharding --> DB0 & DB1
    DB0 & DB1 -.->|Binlog ROW| Canal --> Kafka
    Services -->|REST DSL / 降级回退| ES
    Core -.->|/actuator/prometheus| Obs
```

---

## 二、高并发秒杀、订单支付状态机与一致性闭环（U2 增强）

```mermaid
sequenceDiagram
    autonumber
    participant U as 用户 (wave-web)
    participant GW as OpenResty (U4)
    participant API as VoucherOrderController
    participant RL as RateLimit + AccessToken (Lua)
    participant R as Redis (seckillVoucher.lua)
    participant K as Kafka (spotwave-seckill-order)
    participant C as SeckillOrderConsumer
    participant DQ as Redisson 分区延迟队列 (15min)
    participant DB as ShardingSphere (wave_0 / wave_1)
    participant REC as ReconciliationTaskService

    U->>GW: POST /voucher-order/token/{voucherId}
    GW->>API: 边缘令牌桶放行 -> 校验多维限流(VIP配额) + 会员等级 -> 签发一次性 accessToken
    U->>API: POST /voucher-order/seckill (携带 accessToken)
    API->>RL: 核销 accessToken (seckill_access_token.lua)
    API->>R: seckillVoucher.lua (TIME窗/状态/库存/一人一单/INCRBY -1/写 traceLog Hash)
    API->>K: 同步发送 MessageExtend<SeckillOrderMessage> (acks=all, 指数退避重试)
    API-->>U: 返回 64位 Snowflake orderId (前端弹窗轮询 PROCESSING -> CONFIRMED)

    K->>C: 幂等消费 (messageId 去重 + 手动 ACK)
    C->>DB: 事务扣减 DB 库存 + 写 tb_voucher_order(UNPAID=1) + 写 router + 写 reconcile_log
    C->>DQ: 投递 15 分钟延迟关单任务 (spotwave_order_timeout_close)

    alt 15 分钟内完成支付 (HMAC-SHA256 验签回调 / 模拟支付)
        U->>API: POST /voucher-order/pay/callback 或 /pay/simulate/{orderId}
        API->>DB: CAS 更新 status: UNPAID(1) -> PAID(2) (WHERE id=? AND user_id=? AND voucher_id=? AND status=1)
        opt 后续用户发起退款
            U->>API: POST /voucher-order/refund/{orderId}
            API->>DB: CAS 更新 PAID(2) -> REFUNDED(5) + 释放库存与一人一单 + 唤醒到券订阅队列
        end
    else 15 分钟超时未支付
        DQ->>DB: OrderTimeoutCloseConsumerTask CAS 更新 UNPAID(1) -> TIMEOUT_CLOSED(4)
        DQ->>R: 执行 seckillVoucherRollBack.lua 回补库存 & 释放一人一单资格
        DQ->>R: 唤醒 AutoIssueVoucherService 到券提醒订阅队列候补用户
    else Kafka 投递或落库失败
        C->>R: seckillVoucherRollBack.lua 回滚 (若仍失败写 tb_rollback_failure_log + 触发告警指标)
    end

    loop 周期对账闭环 (ReconciliationTaskService)
        REC->>R: 扫描 spotwave:seckill:trace:log:{voucherId}
        REC->>DB: 核对订单与对账流水 -> 自动修复单边账/漏单/取消未回补
    end
```

---

## 三、架构升级总览（U1–U6）与可控降级开关

所有升级均保留原 API 契约向后兼容，并通过 `spotwave.<feature>.enabled` 配置开关支持一键平滑降级（详见 [docs/UPGRADE_PLAN_U1_U6.md](docs/UPGRADE_PLAN_U1_U6.md)）：

| 编号 | 功能分支 | 核心能力 | 控制开关 / 默认值 | 关键产物 |
| :--- | :--- | :--- | :--- | :--- |
| **U1** | `feat/u1-docker-observability` | Docker Compose 全套栈（MySQL 8 + Redis 7 + Kafka KRaft + Prometheus + Grafana）+ 全链路 Micrometer 埋点 | `spotwave.observability.enabled=true` | `docker-compose.yml`、`docker/grafana/dashboards/spotwave-overview.json`、`docker/healthcheck.ps1/.sh` |
| **U2** | `feat/u2-order-fsm-timeout-cas` | `UNPAID(1) -> PAID(2)/CANCELLED(3)/TIMEOUT_CLOSED(4)/REFUNDED(5)` 状态机 + MySQL CAS 防并发 + HMAC-SHA256 幂等支付回调 + 15 分钟延迟关单回补并唤醒订阅队列 | `spotwave.order-timeout.enabled=true` | `sql/migrations/u2_order_fsm.sql`、`OrderTimeoutCloseConsumerTask`、`VoucherOrderMapper` CAS SQL |
| **U3** | `feat/u3-benchmark-suite` | 5,000+ 分片测试用户/Token 生成器、k6 与 JMeter 4 场景压测套件、自动化账实一致性核对器与压测报告模板 | `spotwave.benchmark.no-cache-endpoint-enabled=false` | `benchmark/scripts/generate_users.py`、`verify_consistency.py`、`benchmark/k6/*.js`、`benchmark/jmeter/spotwave_full_benchmark.jmx`、`benchmark/REPORT.md` |
| **U4** | `feat/u4-openresty-canal-sync` | OpenResty + Lua 网关层 L0 共享字典商户缓存 + 秒杀入口前置令牌桶；Canal 监听 `wave_0/wave_1` Binlog 投递 Kafka 驱动多级缓存异步失效 | `spotwave.canal-sync.enabled=true` | `docker/openresty/nginx.conf`、`docker/openresty/lua/*.lua`、`docker/canal/*`、`CanalBinlogConsumer` |
| **U5** | `feat/u5-elasticsearch-geo-search` | Elasticsearch 8 + IK 中文分词、`geo_distance` 距离过滤与 `function_score`（距离 × 评分 × 热度）综合打分、Kafka 准实时增量同步、全量重建索引与 MySQL+Haversine 自动降级 | `spotwave.search.es.enabled=true` | `docker/elasticsearch/Dockerfile`、`es/spotwave_*_mapping.json`、`SpotWaveSearchService`、`SearchController` |
| **U6** | `feat/u6-wave-ai-assistant` | 独立 `wave-ai` 模块：OpenAI 兼容协议（DeepSeek/Qwen/Gemini 环境变量切换）、3 项业务 Function Calling、探店笔记 RAG 语义检索（含预算解析与 `/shopDetail/{id}` 卡片跳转）、Redis 多轮记忆、用户级限流与 AOP 审计 + 前端悬浮对话窗 | `spotwave.ai.enabled=true` | `wave-ai/`、`SpotWaveAiDataProviderImpl`、`AiAssistantController`、`wave-web/src/components/AiAssistantWidget.vue` |

---

## 四、全链路 Micrometer 量化指标矩阵（U1 + U6）

暴露端点：`GET /actuator/prometheus`，已预置可视化面板 `docker/grafana/dashboards/spotwave-overview.json`：

| 指标名称 | 类型 | 标签（Tags） | 业务与观测含义 |
| :--- | :--- | :--- | :--- |
| `spotwave_seckill_request_total` | Counter | `result`: `success / sold_out / repeat / rate_limited / token_invalid` | 秒杀核心漏斗各阶段拦截与成功吞吐量 |
| `spotwave_cache_access_total` | Counter | `layer`: `l1_caffeine / l2_redis / bloom_reject / db_fallback` | 多级缓存命中分布与布隆过滤器穿透拦截率 |
| `spotwave_kafka_consume_latency_seconds` | Timer | `topic`, `result` | Kafka 异步订单/缓存失效/搜索同步消费 P95/P99 耗时 |
| `spotwave_kafka_dlq_total` | Counter | `topic` | 消费重试耗尽路由至 `.dlq` 死信队列次数 |
| `spotwave_reconcile_mismatch_total` | Counter | `type` | 定时对账识别的单边账、漏单及取消未回补异常数 |
| `spotwave_rollback_failure_total` | Counter | `operate` | Redis 回滚二次失败落库 `tb_rollback_failure_log` 告警数 |
| `spotwave_ai_request_total` | Counter | `action`, `outcome` | `wave-ai` 智能助手请求量与成功率 |
| `spotwave_ai_latency_seconds` | Timer | `action`, `outcome` | `wave-ai` 对话端到端响应延迟分布 |

---

## 五、技术栈与多模块工程结构

### 5.1 精确版本矩阵
- **后端**：JDK `17`、Spring Boot `3.5.4`、MyBatis-Plus `3.5.7`、Redisson `3.52.0`、Caffeine、Spring Kafka、ShardingSphere-JDBC `5.3.2`（显式锁定 `snakeyaml: 1.33` + `wave-sharding` 兼容补丁）、Hutool `5.8.25`、Fastjson2 `2.0.9`（严格统一禁用 1.x）、Knife4j `4.3.0`、Actuator + Micrometer Prometheus。
- **基础设施**：MySQL `8.0`（ROW Binlog）、Redis `7`、Apache Kafka `3.8`（KRaft 免 ZooKeeper）、OpenResty `1.25`、Canal `1.1.7`、Elasticsearch `8.15.3`（IK 分词）、Prometheus + Grafana。
- **前端（`wave-web`）**：Vue `3.5+`、Vite `6`、Vue Router `4.5+`、Pinia `3` + 持久化插件、Element Plus `2.9+`、Axios `1.8+`、`json-bigint`（无损解析 64 位 Snowflake `Long` ID）。

### 5.2 目录总览（22 个 Maven Reactor 构件 + 前端 + 基础设施 + 压测）
```text
spot-wave
├── docs/                                  # M1-M6 基线计划 & U1-U6 增量升级方案
├── docker-compose.yml                     # U1/U4/U5 一键容器化基础设施编排
├── docker/                                # MySQL/Prometheus/Grafana/OpenResty/Canal/ES 配置与健康检查脚本
├── benchmark/                             # U3 5,000+ 用户生成、k6/JMeter 4场景压测、账实校验与报告模板
├── sql/                                   # 双库 23 表建表脚本、测试数据与 U2 迁移脚本
├── wave-common/                           # 统一响应、枚举（含 U2 OrderStatus FSM）、异常、全局处理器与常量
├── wave-parameter/                        # 全部请求 DTO 与响应 VO（含 U2 支付/U5 搜索）
├── wave-sharding/                         # ShardingSphere 5.3.2 + SnakeYAML 1.33 兼容补丁与路由计算器
├── wave-id-generator-framework/           # Redis Lua (workAndDataCenterId.lua) + Snowflake 自动装配
├── wave-redis-tool-framework/             # Redis 序列化、spotwave:* 强类型 Key、3份限流/令牌 Lua 与指标监听
├── wave-redisson-framework/               # 4类分布式锁、防重、布隆过滤器、分区隔离延迟队列
├── wave-mq-framework/                     # MessageExtend、指数退避生产者、幂等/手动ACK/DLQ/耗时指标消费者
├── wave-ai/                               # U6 智能助手模块（OpenAI兼容客户端、RAG、Tool、Redis记忆、AOP审计）
├── wave-core-service/                     # 核心业务服务（12 Controllers + Services + Canal/ES/AI 集成 + Lua）
└── wave-web/                              # Vue 3 + Vite 6 全栈前端（10 核心页面 + 悬浮 AI 助手组件）
```

---

## 六、双库 23 表分库分表路由说明

每座物理库（`wave_0`、`wave_1`，`utf8mb4`）均包含 **7 张广播表 + 8 组逻辑分片表（每组 `_0` / `_1` 共 16 张物理表）= 23 张物理表**：
- **7 张广播表**：`tb_shop`、`tb_shop_type`、`tb_blog`、`tb_blog_comments`、`tb_follow`、`tb_sign`、`tb_rollback_failure_log`
- **8 组逻辑分片表**：
  - `tb_user` / `tb_user_info`：按 `id` / `user_id` 分库（`MOD 2`）、`intdiv(2) % 2` 分表
  - `tb_user_phone`：按 `phone`（`HASH_MOD 2`）分库分表（手机号登录索引表）
  - `tb_voucher` / `tb_seckill_voucher`：按 `id` / `voucher_id` 分库（`MOD 2`）、`intdiv(2) % 2` 分表
  - `tb_voucher_order`：按 `user_id` 分库（`MOD 2`）、按 `voucher_id` 分表（`MOD 2`），支持 U2 支付状态机 CAS 更新
  - `tb_voucher_order_router` / `tb_voucher_reconcile_log`：按 `order_id`（`HASH_MOD 2`）分库分表，支持单订单号精准路由与对账审计

---

## 七、快速启动与验证指南

### 7.1 一键拉起基础设施与监控（U1 / U4 / U5）
```bash
# 拉起 MySQL 8 (自动导入双库23表) + Redis 7 + Kafka KRaft + Prometheus + Grafana + OpenResty + Canal + ES(IK)
docker compose up -d

# 一键健康检查（Windows PowerShell / Linux Bash）
./docker/healthcheck.ps1
# 或 ./docker/healthcheck.sh
```
- Grafana 监控大盘：`http://127.0.0.1:3000`（默认 `admin / spotwave123`，已自动加载 **SpotWave Overview**）
- Prometheus：`http://127.0.0.1:9090`
- OpenResty L0 边缘网关入口：`http://127.0.0.1:8080`
- Elasticsearch 8（IK 分词）：`http://127.0.0.1:9200`

### 7.2 后端编译、全量单测与服务启动
```bash
# 运行全部 22 个 Maven 模块编译与 35 项自动化单元测试
mvn test

# 可选：配置 U6 AI 大模型提供商（支持 deepseek / qwen / gemini / openai；未配置 API Key 时自动启用本地 RAG+Tool 合成降级）
export SPOTWAVE_AI_PROVIDER=deepseek
export SPOTWAVE_AI_API_KEY=your_api_key

# 启动核心应用（默认监听 http://127.0.0.1:8081）
mvn -pl wave-core-service spring-boot:run
```
- Knife4j API 文档：`http://127.0.0.1:8081/doc.html`
- Prometheus 指标端点：`http://127.0.0.1:8081/actuator/prometheus`

### 7.3 前端开发与生产构建
```bash
cd wave-web
npm install
npm run build
npm run dev   # http://127.0.0.1:5173（右下角内置 SpotWave AI 悬浮助手入口）
```

### 7.4 高并发压测与账实一致性验证（U3）
```bash
# 1. 生成 5,000 名分片测试用户、SQL 导入文件、Redis Token RESP 与压测 CSV
python benchmark/scripts/generate_users.py --count 5000 --out-dir benchmark/data

# 2. 执行 k6 四大核心场景（热点商户查询 / 高并发秒杀 / 缓存穿透 / 限流降级）
k6 run benchmark/k6/01_hot_shop_query.js
k6 run benchmark/k6/02_seckill_flash_sale.js
k6 run benchmark/k6/03_cache_penetration_attack.js
k6 run benchmark/k6/04_rate_limit_protection.js

# 3. 压测结束后自动核对 Redis 剩余库存 + DB 有效订单数 == 初始库存，且无一人多单与未修复对账异常
python benchmark/scripts/verify_consistency.py --voucher-id 2001 --init-stock 500
```
详细压测调优基线与结果填写模板见 [benchmark/REPORT.md](benchmark/REPORT.md)。

### 7.5 核心接口联调速查
- **秒杀与支付闭环（U2）**：`POST /voucher-order/token/{voucherId}` → `POST /voucher-order/seckill` → `GET /voucher-order/result/{orderId}` → `POST /voucher-order/pay/simulate/{orderId}` / `POST /voucher-order/pay/callback` → `POST /voucher-order/refund/{orderId}`
- **ES 混合搜索（U5）**：`POST /search/admin/rebuild` → `POST /search/shops` / `POST /search/blogs`
- **AI 本地助手（U6）**：`POST /ai/rag/reindex` → `POST /ai/chat`（如“推荐附近适合约会且人均 150 以内的安静餐厅”）→ `GET /ai/history/{sessionId}`
