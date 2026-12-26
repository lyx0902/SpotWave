# SpotWave 架构增量升级实施计划（U1 – U6）

> **基线版本**：`v1.0.0-baseline`（`main`）  
> **分支规范**：每个升级项均在独立功能分支 `feat/<upgrade-name>` 上实施并通过全量编译/单测/脚本校验门禁，随后以 `--no-ff` 合并回 `main`（保留所有 `feat/*` 功能分支轨迹）。  
> **统一规范**：Java 包名 `com.spotwave.*`、Redis 前缀 `spotwave:`、所有新增能力均提供 `spotwave.<feature>.enabled: true/false` 配置开关可控降级、严格保持原有基线 API 契约向后兼容。

---

## 升级总览与分支规划

| 升级编号 | 功能分支 | 核心目标 | 降级开关 | 验证门禁 |
| :--- | :--- | :--- | :--- | :--- |
| **U1** | `feat/u1-docker-observability` | 一键 Docker Compose（MySQL 8 / Redis 7 / Kafka KRaft / Prometheus / Grafana）+ 全链路 Micrometer 埋点与 Dashboard | `spotwave.observability.enabled` | `mvn test -o`（含 6 项指标全量断言）+ Compose / JSON 语法验证 |
| **U2** | `feat/u2-order-fsm-timeout-cas` | 订单支付状态机（UNPAID/PAID/CANCELLED/TIMEOUT_CLOSED/REFUNDED）、HMAC 幂等支付回调、CAS 防并发写、15 分钟分片延迟关单与到券唤醒 | `spotwave.order-timeout.enabled` | `mvn test -o`（含 FSM/CAS 并发冲突/HMAC 验签/延迟关单单测） |
| **U3** | `feat/u3-benchmark-suite` | 5,000+ 压测用户与 Token 生成器、k6 + JMeter 双套 4 场景压测脚本、自动数据一致性校验脚本与 `benchmark/REPORT.md` | `spotwave.benchmark.no-cache-endpoint-enabled` | 脚本语法与自测通过 + `mvn test -o` |
| **U4** | `feat/u4-openresty-canal-sync` | OpenResty + Lua 网关级共享字典缓存与前置令牌桶 + Canal Binlog 订阅 `wave_0`/`wave_1` 投递 Kafka 异步缓存失效与重建 | `spotwave.canal-sync.enabled` | `mvn test -o`（含 Canal Binlog 消费单测）+ Nginx/Lua 配置校验 |
| **U5** | `feat/u5-elasticsearch-geo-search` | Elasticsearch 8 + IK 中文分词 + `geo_distance` 与 `function_score`（距离×评分×热度）混合排序 + Kafka 准实时增量同步 + 全量重建索引 | `spotwave.search.es.enabled` | `mvn test -o`（含 ES DSL 构造、同步消费与降级回退单测） |
| **U6** | `feat/u6-wave-ai-assistant` | 新增 `wave-ai` 模块（OpenAI 兼容协议 DeepSeek/Qwen/Gemini 切换、Function Calling 3 大业务工具、探店笔记 RAG、Redis 多轮记忆、AI 限流与 AOP 审计）+ `wave-web` 悬浮 AI 对话入口 | `spotwave.ai.enabled` | `mvn test -o` + `wave-web npm run build` 零报错 |

---

## U1：一键容器化部署 + 全链路可观测性监控

### 1. 改动模块
- 根目录新增 `docker-compose.yml` 与 `docker/`（MySQL Binlog 配置、Prometheus 抓取配置、Grafana 自动装配 Datasource + `spotwave-overview.json` 仪表盘、一键健康检查脚本 `healthcheck.ps1` / `healthcheck.sh`）。
- 后端埋点模块：`wave-redis-rate-limit-framework`、`wave-mq-consumer-framework`、`wave-core-service`。

### 2. 指标与接口变更
- 新增 Micrometer 自定义指标（通过 `spotwave.observability.enabled` 控制）：
  - `spotwave_seckill_request_total{result="success|sold_out|repeat|rate_limited|token_invalid"}`
  - `spotwave_cache_access_total{layer="l1_caffeine|l2_redis|bloom_reject|db_fallback"}`
  - `spotwave_kafka_consume_latency_seconds{topic,group,outcome}`
  - `spotwave_kafka_dlq_total{topic,group}`
  - `spotwave_reconcile_mismatch_total{type}`
  - `spotwave_rollback_failure_total{operate}`
- 沿用 `/actuator/prometheus` 与 `/actuator/health`，无破坏性接口变更。

### 3. 向后兼容性与回滚预案
- `MeterRegistry` 通过 `ObjectProvider` 可选注入，关闭开关或无监控后端时零开销降级。
- 回滚预案：设置 `spotwave.observability.enabled=false` 或 `git revert` 该 merge 提交即可完整回退。

---

## U2：完整订单支付状态机 + 超时自动关单 + CAS 防并发写

### 1. 改动模块
- `wave-common`：升级 `OrderStatus` 枚举并内置状态流转合法性校验 `canTransitionTo(OrderStatus)`；
- `wave-parameter`：新增 `PaymentCallbackDto`、`OrderPaymentVo`、`OrderTimeoutMessageDto`；
- `wave-core-service`：`VoucherOrderMapper`（CAS 条件更新 SQL）、`VoucherOrderService`（支付回调 HMAC-SHA256 验签 + 幂等支付 + 退款 + 超时关单）、`OrderTimeoutCloseConsumerTask`（复用 `wave-service-delay-queue-framework` 分片延迟队列）、`VoucherOrderController`；
- `sql/`：增量迁移脚本 `sql/migrations/u2_order_fsm.sql` 并同步 `wave_0.sql` / `wave_1.sql` 状态注释与索引。

### 2. 状态机与 CAS 约束
- 状态流转：`UNPAID(1) -> PAID(2) | CANCELLED(3) | TIMEOUT_CLOSED(4)`；`PAID(2) -> REFUNDED(5) | CANCELLED(3)`。
- 所有写操作均执行 `WHERE id = ? AND user_id = ? AND voucher_id = ? AND status = ?` 条件 CAS 更新，受影响行数不为 1 立即拒绝，杜绝“支付回调与 15 分钟超时关单并发冲突”。
- 新增接口：`POST /voucher-order/pay/callback`（幂等验签）、`POST /voucher-order/pay/simulate/{orderId}`、`POST /voucher-order/refund/{orderId}`。

### 3. 向后兼容性与回滚预案
- 保留原 `/voucher-order/seckill`、`/voucher-order/cancel`、`/voucher-order/my` 等全部接口契约。
- 关闭 `spotwave.order-timeout.enabled=false` 即停止投递 15 分钟延迟关单任务，不影响下单主链路。

---

## U3：可复现高并发压测套件与性能调优基线

### 1. 改动模块
- 新增 `benchmark/` 目录：
  - `benchmark/scripts/generate_users.py`：批量生成 5,000+ 测试用户 SQL、Redis Token 导入脚本与 `users_tokens.csv`；
  - `benchmark/k6/`：4 个场景脚本（热点商户无缓存 vs 多级缓存、高并发秒杀、布隆过滤器穿透攻击、限流降级保护）；
  - `benchmark/jmeter/spotwave_full_benchmark.jmx`：4 线程组完整 JMeter 压测计划；
  - `benchmark/scripts/verify_consistency.py`：自动化对账脚本（核对 `Redis 剩余库存 + DB 有效订单 == 初始库存`、零一人多单、对账流水零异常）；
  - `benchmark/REPORT.md`：压测基线与调优报告模板。
- `wave-core-service`：`TestController` 新增受开关控制的 `/test/shop-no-cache/{id}` 对照端点（`spotwave.benchmark.no-cache-endpoint-enabled`）。

### 2. 向后兼容性与回滚预案
- 纯增量目录 + 可选测试探针，默认不影响线上核心业务；关闭探针开关即可禁用无缓存直查接口。

---

## U4：OpenResty 网关层前置保护 + Canal Binlog 异步缓存同步

### 1. 改动模块
- `docker/openresty/`：`nginx.conf`、`lua/shop_cache.lua`（`ngx.shared.spotwave_shop_cache` 共享字典缓存）、`lua/seckill_token_bucket.lua`（前置令牌桶限流）、`lua/cache_evict.lua`；
- `docker/canal/`：`canal.properties`、`instance.properties` 订阅 `wave_0` / `wave_1` MySQL ROW Binlog 并输出至 Kafka `spotwave-canal-binlog`；
- `docker-compose.yml`：接入 `openresty` 与 `canal-server` 服务；
- `wave-core-service`：`com.spotwave.core.canal.*`（`CanalSyncProperties`、`CanalBinlogMessage`、`CanalBinlogConsumer`）消费 Binlog 驱动多实例 Caffeine + Redis 缓存异步失效与重建。

### 2. 向后兼容性与回滚预案
- OpenResty 作为前置反代层，直连 `8081` 原端口完全不受影响；
- 设置 `spotwave.canal-sync.enabled=false` 可一键停用 Binlog 消费并回退至业务内同步缓存失效模式。

---

## U5：Elasticsearch 商户与探店全文搜索 + GEO 混合排序

### 1. 改动模块
- `docker/elasticsearch/Dockerfile`（Elasticsearch 8.15 + IK 中文分词插件）并接入 `docker-compose.yml`；
- `wave-parameter`：新增 `HybridSearchDto`、`ShopSearchResultVo`、`BlogSearchResultVo`；
- `wave-core-service`：
  - `resources/es/spotwave_shop_mapping.json`、`spotwave_blog_mapping.json`；
  - `com.spotwave.core.search.*`：`SearchProperties`、`SearchQueryDslBuilder`（IK 分词 `multi_match` + 类目过滤 + `geo_distance` + `function_score` 距离×评分×热度综合打分）、`ElasticsearchRestClient`、`SearchSyncProducer`、`SearchSyncConsumer`、`SpotWaveSearchService`、`SearchController`（`/search/shops`、`/search/blogs`、`POST /search/admin/rebuild`）。

### 2. 向后兼容性与回滚预案
- 当 `spotwave.search.es.enabled=false` 或 ES 不可达时，`SpotWaveSearchService` 自动无感降级回 MySQL + Redis GEO 查询，保障搜索接口高可用。

---

## U6：SpotWave AI 智能本地生活助手（RAG + Function Calling）

### 1. 改动模块
- 新增独立后端模块 `wave-ai`（注册入根 `pom.xml`，由 `wave-core-service` 引入）：
  - 多模型兼容协议客户端：`OpenAiCompatibleChatClient` + `OpenAiCompatibleEmbeddingClient`（通过 `SPOTWAVE_AI_BASE_URL` / `SPOTWAVE_AI_API_KEY` / `SPOTWAVE_AI_MODEL` 自由切换 DeepSeek / Qwen / Gemini / OpenAI，未配置密钥时提供本地工具+RAG 合成降级）；
  - Function Calling 工具层：`AiToolRegistry` + `SpotWaveAiDataProvider` SPI，落地 3 大工具（查附近高分商户、查可抢秒杀券、查个人订单与到券订阅状态）；
  - 探店笔记 RAG：`BlogRagVectorStore`（Redis `spotwave:ai:rag:*` 持久化 + 内存余弦检索）与 `BlogRagService`（语义推荐 + 必带 `/shopDetail/{shopId}` 跳转链接）；
  - 工程治理：`RedisConversationMemory`（`spotwave:ai:memory:{userId}:{sessionId}` 多轮滑动窗口记忆）、复用 `wave-redis-rate-limit-framework` 的用户级 AI 限流、`@AiAuditLog` + `AiAuditAspect` AOP 审计日志与 Micrometer 指标。
- `wave-core-service`：实现 `SpotWaveAiDataProviderImpl` 与 `AiAssistantController`（`POST /ai/chat`、`GET/DELETE /ai/history/{sessionId}`、`POST /ai/rag/reindex`）。
- `wave-web`：新增悬浮 AI 助手组件 `src/components/AiAssistantWidget.vue` 挂载至 `App.vue`，支持快捷提问、多轮对话、工具调用徽章与一键跳转 `/shopDetail/:id`。

### 2. 向后兼容性与回滚预案
- 设置 `spotwave.ai.enabled=false` 即完全关闭 AI 路由调用与工具执行，不影响任何基线业务接口与前端主流程。
