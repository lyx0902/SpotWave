# SpotWave 全仓深度代码审计与四阶段改进方案

> 审计基准日期：2026-12-29（基于当前工作区最新状态，含 [IMPROVE.md](IMPROVE.md) 中的本地加固改动）
> 审计方式：4 条并行只读核验线（秒杀与订单一致性 / 鉴权安全与基础设施框架 / 分库分表与搜索缓存 / Vue 3 前端与压测套件）

---

## 一、已验证干净的基线能力

以下在 [IMPROVE.md](IMPROVE.md) 及既有实现中已完成的能力，经本次代码级复核确认无问题：
- `/user/{id:[0-9]+}` 与 `/user/info/{id:[0-9]+}` 已收敛为数字正则，不绕过 `/user/me`、`/user/profile`、`/user/sign`、`/user/logout`。
- `RefreshTokenInterceptor` 入口与完成后清理 `ThreadLocal`，订单详情/路由/轮询按用户归属校验（越权返回 `4001`）。
- 订单表 `active_guard` 可空生成列唯一约束（仅状态 `1/2/6` 互斥）与 `OrderTimeoutRecovery` 60s 兜底扫描闭环。
- `CanalRecoveryConfig` 独立死信重放容器与 Prometheus `spotwave_canal_dead_letters_total` / `spotwave_edge_ready` 告警指标对齐。
- `sql/wave_0.sql`、`sql/wave_1.sql` 全部种子数据分片落位与 `shardingsphere.yaml` 完全匹配；前端 `json-bigint` 64 位 ID 保真一致。

---

## 二、待修复漏洞与缺陷清单（按优先级分级）

### P0 级（资损 / 超卖 / 丢单 / 高危安全 / 核心功能失效 — 共 9 项）

| 编号 | 主题 | 精确文件与位置 | 根因与影响 | 修复方案 |
| :--- | :--- | :--- | :--- | :--- |
| **P0-1** | 秒杀回滚 `DEL stockKey` 引发超卖风暴 | `wave-core-service/.../lua/seckillVoucherRollBack.lua:43-52`<br>`VoucherOrderService.java:234-244` | 失败回滚直接 `DEL stockKey`；高并发下 Kafka 仍有在途扣减时，后续请求命中状态 `4` 无锁回源 DB 重载偏大库存，引发批量超卖与反复删键雪崩。 | Lua 为 `operateType=2/3` 改 `HEXISTS` 幂等校验 + 原子 `INCRBY +1`；状态 `4` 懒预热加分布式单飞锁。 |
| **P0-2** | 双重回滚 + Lua 缺幂等保护误删有效限购 | `AbstractConsumerHandler.java:118-120`<br>`SeckillOrderConsumer.java:58-72`<br>`SeckillOrderDlqConsumer.java:32-55`<br>`seckillVoucherRollBack.lua:43-47` | 重试耗尽时同时触发 `onDeadLetter` 与 `SeckillOrderDlqConsumer` 执行两次 `ROLLBACK_STOCK_AND_USER`，且 Lua 对 `operateType=2/3` 无幂等校验；间隙重新下单成功的用户会被第二次 DLQ 回滚 `SREM` 误清限购资格。 | Lua 对 `operateType=2/3` 加 `HEXISTS` 幂等保护；回滚收敛为单一职责执行点；`SREM` 前确认 DB 无该用户活跃单。 |
| **P0-3** | `@Transactional` 内提前触发 Redis/Kafka 副作用 & 改库存锁在事务内 | `VoucherOrderService.java:344-351, 530-571`<br>`SeckillVoucherService.java:174-245` | 落库/退单/关单在 DB 提交前就执行 Lua 回补、写 `CONFIRMED` 轮询缓存、记 Top 榜、发延迟任务与唤醒订阅；事务回滚后两端永久分裂；`recordFailure` 缺 `REQUIRES_NEW`；`updateStock` 锁在事务内释锁丢更新并用 `SET` 覆盖在途库存。 | 所有非事务副作用迁移至 `TransactionSynchronization.afterCommit()`；`recordFailure` 加 `REQUIRES_NEW`；`updateStock` 改“外层锁 + `TransactionTemplate` + 原子 SQL + 提交后 `INCRBY`”。 |
| **P0-4** | Kafka 24h `"PROCESSING"` 去重键宕机永久丢单 + DLQ 异步不等待 | `AbstractConsumerHandler.java:82-92, 115-156` | 消费前即写入 24h `"PROCESSING"` 去重键，进程崩溃或重平衡后重试被误判重复并直接 ACK 永久丢单；`routeToDlq` 未 `.get()` 即提交源 offset，Broker 异常丢死信。 | `"PROCESSING"` 改短租约（30–60s），仅成功后延至 24h `"DONE"`；DLQ 同步 `.get(timeout)` 确认后再标 `"DLQ"` 并 ACK。 |
| **P0-5** | `traceId` 未校验裸拼 Lua JSON 致 14 天对账瘫痪 | `seckillVoucher.lua:60-64`<br>`seckillVoucherRollBack.lua:55-58`<br>`ReconciliationTaskService.java:114`<br>`SeckillOrderDto.java:29` | 客户端任意 `traceId` 直接 `string.format` 拼入 JSON；含引号/反斜杠即污染 `traceLog` Hash；`ReconciliationTaskService` 无单条 `try/catch`，一条脏记录中断整批次及后续券对账 14 天。 | Lua 统一使用 `cjson.encode({...})`；`traceId` 服务端生成或严格正则 `^[A-Za-z0-9_-]{1,64}$`；对账循环加单条异常隔离计入 `manualRequired`。 |
| **P0-6** | 限流惩罚永久内存黑名单泄漏 + `ACTIVITY` 全局自毁 DoS | `RateLimitAccessList.java:20-63`<br>`ProgressivePenaltyPolicy.java:35-63`<br>`VoucherOrderService.java:900-918` | `localBlacklist` 为永不过期内存 `Set`，临时封禁在节点内变永久；秒杀活动级 `ACTIVITY:{voucherId}` 只要超限 5 次即被全局拉黑，整场活动对全网用户不可用；共享活动桶混入单用户 VIP 倍率被普通请求截断丢令牌。 | 本地黑名单改带过期时间戳 `ConcurrentHashMap`/Caffeine，Redis 改单主体独立 Key `SET EX`；惩罚仅限 `USER`/`IP`，严禁拉黑 `ACTIVITY`/`API`；活动桶不叠加单用户 VIP 倍率。 |
| **P0-7** | 认证与越权高危组合（OTP 泄漏 + 写接口免登 + 无 RBAC） | `UserController.java:37-41`<br>`WebMvcConfig.java:43, 58`<br>`VoucherOrderController.java:121-165`<br>`VoucherController.java:46-68`<br>`SearchController.java:37-42`<br>`AiAssistantController.java:57-68` | ① `POST /user/code` 无频控并在响应/日志明文回显 OTP，任意账号可接管；② `/shop/**` 与 `/upload/**` 放行全部方法，免登可新增/篡改商户与上传/删图；③ 全站无角色体系，任意普通用户可调 `pay/simulate` 免费支付、发券、改库存、重建 ES/RAG、看告警日志。 | OTP 回显仅限非生产 profile 开关且默认关闭，加 60s 冷却与频控；收窄 `/shop/**` 为只读路径并移除 `/upload/**` 免登；建立 `USER/MERCHANT/ADMIN` RBAC 拦截器；非 `dev/test` 禁用模拟支付。 |
| **P0-8** | 支付回调缺金额核验、缺 `nonce` 防重放、硬编码默认密钥 | `VoucherOrderService.java:387-458`<br>`application.yml:59` | 未校验 `payAmount == voucher.payValue`；未用 Redis 对 `nonce` 去重防重放；`PAID` 重放未核对 `payTradeNo` 掩盖渠道重复扣款；HMAC 用 `equalsIgnoreCase` 且默认密钥硬编码。 | 强校验金额一致；`nonce` `SET NX EX 600` 防重放；`PAID` 核对 `payTradeNo` 不一致即告警；`MessageDigest.isEqual` + UTF-8；非 dev 禁默认密钥启动。 |
| **P0-9** | AI 助手硬编码杭州坐标致搜店恒为空 + 压测校验脚本必 401 且未查实库 | `AiAssistantWidget.vue:170-175`<br>`SpotWaveAiDataProviderImpl.java:56-68`<br>`verify_consistency.py:57-115`<br>`benchmark/REPORT.md:19-24` | ① 前端硬编码杭州 `(120.15,30.25)` 与上海种子店差 165km，后端 `radiusKm=10` 致附近搜店恒返 `[]`；② `verify_consistency.py --trigger-reconcile` 缺 token 必 401 且从未实查 Redis/MySQL；`REPORT.md` 漏 `-P13306` 与 `SPOTWAVE_BENCHMARK_NO_CACHE=true`。 | 前端默认改上海 `(121.4737,31.2304)` 并支持浏览器定位 + 后端无结果自动扩径；`verify_consistency.py` 补 token 鉴权与真实 Redis + `wave_0/wave_1` 核查；修正 `REPORT.md` 与 `01` 脚本 `checks` 阈值。 |

---

### P1 级（一致性边界 / 搜索 / 边缘网关 / CDC / 框架 / 前端核心功能 — 共 12 项）

- **P1-1 幽灵订单与无限 `SREM` 循环**：`VoucherOrderService.java:268-311`、`ReconciliationTaskService.java:138-191` — Kafka 超时/慢消费被对账回滚后晚到消费仍建单，对账分支未校验活跃单上的 `:rollback/:cancel`；`duplicateActive > 0` 漏退库存触发对账误删限购集。
- **P1-2 前置令牌额度 DoS**：`VoucherOrderService.java:212-229`、`seckill_access_token.lua:30-37` — 资格与时间窗校验晚于令牌签发扣额，无资格用户可耗尽额度；Key 缺失静默放行；TTL 硬编码 `180L`。
- **P1-3 ES 启动缺 Mapping 与同步静默丢失**：`SpotWaveSearchService.java:63-135`、`ElasticsearchRestClient.java:31-105`、`SearchSyncConsumer.java:59-75` — 启动未初始化 Mapping，首次写入动态建表永久丢失 `geo_point`/IK 且 `rebuild` 不修复；`bulkUpsert` 忽略单条 `errors:true`；消费者丢弃 `false` 不重试不入 DLQ。
- **P1-4 Canal CDC 失效风暴与布隆缺失**：`CanalBinlogConsumer.java:63-137`、`docker/canal/instance.properties:10` — 秒杀每次扣库触发全集群 L1 失效广播；新增商户未加 `"shop"` 布隆过滤器；广播表双库订阅产生双倍事件；良性 DDL 早于 `isDdl` 检查误入 DLQ 告警。
- **P1-5 OpenResty Lua 竞态与安全缺陷**：`docker/openresty/nginx.conf`、`seckill_token_bucket.lua`、`shop_cache.lua`、`cache_evict.lua` — 多 Worker 共享字典无锁竞态、限流与缓存拦截 `OPTIONS` 预检并吞 CORS 头、冷穿透无 `resty.lock` 单飞、驱逐接口弱鉴权且未校验数字参数/未转义 JSON。
- **P1-6 应用与传输安全加固**：无盐 MD5 + 原哈希直登（`UserService.java:89-93`）、`Fastjson2JsonRedisSerializer` 无白名单 `SupportAutoType`、免登 `GET /user/info/{id}` 触发分片写库 DoS、`X-Forwarded-For` 左侧伪造绕过 IP 限流、上传缺魔数校验/根目录边界/`nosniff`、CORS `* + credentials`、`/test/**` 与 `/actuator/**` 未按环境隔离。
- **P1-7 DDL 兼容、路由诊断偏差与跨库事务**：`sql/migrations/u2_order_fsm.sql` 用 MariaDB 专有 `ADD COLUMN IF NOT EXISTS` 在 MySQL 8.0 报 1064；`ShardingRouteCalculator.hashModIndex` 对 `Long` 用 `String.hashCode()` 约 50% 偏差；跨库写订单/库存/路由表默认 `LOCAL` 事务无 XA 2PC。
- **P1-8 核心业务边界与事务后置**：`BlogService.queryBlogOfFollow` 同毫秒翻页未累加 `safeOffset` 致死循环；`toggleLikeBlog` 并发点赞竞态；`FollowService.commonFollows` 未回填种子用户 `FOLLOW_SET` 恒返空；商户/笔记/关注在 `@Transactional` 提交前写缓存发 Kafka。
- **P1-9 分布式框架健壮性**：`DelayQueueContext` 破坏性 `poll()` 异常/停机丢任务且 Redis 故障死循环空转；`workAndDataCenterId.lua` 无租约 1024 次碰撞；`LocalLockCache` 淘汰在用锁与 `ServiceLockAspect` 缺 `@Order`；`ReconciliationTaskService` 每 60s `HGETALL` 14 天大 Hash 且补偿后未闭环 `RollbackFailureLog`。
- **P1-10 `wave-ai` 稳定性**：`AiToolRegistry` 遇异常 JSON 抛 500；3 轮工具调用未收口且回退仍报远端模型名；`BlogRagService` 重建不清旧向量且 1536/128 维静默返回 0 分；`RedisConversationMemory` 并发丢消息且 `localFallback` 死代码无界增长。
- **P1-11 Vue 3 前端功能缺陷**：`ShopListView` 全分类 GEO 查 `shop:geo:0` 恒空且未接 U5 ES `/search/shops`；`BlogDetailView` 跨笔记跳转不刷新；`InfoOtherView` 切账号残留旧关注；Axios `12s` 超时掐断 `/ai/chat`；`BlogEditView` 删图 `<button>` 缺 `type="button"` 触发表单提交丢草稿；`AiAssistantWidget` 退出/换号不清空上一用户聊天记录。
- **P1-12 压测脚本准确性**：`02_seckill_high_concurrency.js` 遇 `3008` 重复下单、遗漏关键错误码、用 `Number(VOUCHER_ID)` 截断 Snowflake ID；`04_rate_limit_protection.js` 与 `REPORT.md` 指标名写错且缺阻断阈值。

---

### P2 级（体验、运维、扩展与规范 — 共 8 项）

1. **ES 新内容零分陷阱与互动同步**：`log1p(0)=0` 致新店/新笔记综合分为 `0.0`（改 `log2p`）；点赞/评论补发 ES 增量同步。
2. **Redis Cluster 与分片扩展**：秒杀 Key 补 `{voucherId}` hash tag + `SECKILL_ORDER_USERS` TTL；错开 `HASH_MOD` 库表算法消除 50% 空分片；广播表改 Snowflake ID 防双库自增漂移；JDBC URL 补 `yearIsDateType=false`。
3. **Docker 边界与消费组卫生**：内部端口绑定 `127.0.0.1:`、Canal 最小复制账号与密码参数化；`CacheInvalidateConsumer` 改 `auto.offset.reset=latest`，DLQ 同步清商户 L1。
4. **运营统计与读路径布隆**：Top 买家榜改为 `PAID` 记榜、`REFUNDED` 扣减；订阅唤醒改原子 `ZPOPMIN`/`zRemove > 0`；粉丝/关注数改原子 SQL；`voucher`/`user` 布隆接入读路径并移除 `ShopService` 每次 L1 未命中多余的 `shopFilter.count()`。
5. **AI 安全治理**：匿名请求改可信 IP 限流、禁止匿名互查 `/ai/history/{sessionId}`；RAG 片段移出 `system` 消息防间接 Prompt Injection；预算正则排除“人均 150 以上”。
6. **前端引导与交互打磨**：首页/顶栏新增「限时秒杀」精选直达入口；补 `ElMessageBox.confirm` 取消 `catch`、轮询改递归 `setTimeout` + 静默错误开关、`Login/Register` 校验与 `redirect` 回跳、定时器清理、订阅列表展示券名与跳转链接。
7. **防重与内存缓冲**：`@RepeatExecuteLimit` SpEL 改空安全 `#dto?.voucherId`；4 处 `CopyOnWriteArrayList` 环形缓存改有界并发队列。
8. **压测完整性**：JMeter 补前置令牌步骤、响应断言与独立 CSV 作用域；`generate_users.py` 补 `SET NAMES utf8mb4;`。

---

## 三、四阶段实施路线图

| 阶段 | 覆盖范围 | 验收门禁 |
| :--- | :--- | :--- |
| **Phase 1：资损与高并发强一致修复** | P0-1 ~ P0-6、P1-1 ~ P1-2 | 全量 `mvn test` 绿灯 + 新增 Lua 幂等/防超卖、`afterCommit`、Kafka 短租约、限流防 `ACTIVITY` 自毁单测 |
| **Phase 2：安全加固与网关/CDC 稳定** | P0-7 ~ P0-8、P1-4 ~ P1-6 | 鉴权/RBAC/支付回调/BCrypt/Fastjson2 白名单/Canal 防风暴单测 + OpenResty 语法校验 |
| **Phase 3：搜索、分片、核心与 AI 修复** | P1-3、P1-7 ~ P1-10、P2-1 ~ P2-5 | ES Mapping/别名/`log2p`、路由计算、Feed/点赞/关注、延迟队列与 `wave-ai` 容错单测全通过 |
| **Phase 4：前端全修 + 秒杀专区 + 压测闭环** | P0-9、P1-11 ~ P1-12、P2-6 ~ P2-8 | `wave-web` `npm run build` 零报错 + `verify_consistency.py` 实库验证 + 全量回归 |
