# SpotWave 分阶段工程实施计划（Milestone 1 – Milestone 6）

## 0. 全局架构规范与红线约束

### 0.1 品牌与坐标规范
- **平台名称**：`SpotWave`（本地生活点评与高并发优惠券秒杀平台）
- **Git 仓库 / 根 Maven artifactId**：`spot-wave`
- **Maven groupId**：`com.spotwave`
- **Java 基础包名**：`com.spotwave`
- **模块命名**：8 个后端 Maven 模块（`wave-*`）+ 1 个 Vue 3 前端模块（`wave-web`）
- **分片数据库**：`wave_0`、`wave_1`（字符集 `utf8mb4`，排序规则 `utf8mb4_unicode_ci`）
- **Redis Key 统一前缀**：`spotwave:`
- **Clean-Room 工程准则**：全仓库代码、注释、配置、SQL、Redis Key、前端与文档均保持独立原创命名，零 `TODO`、零空方法体、零第三方教程或开源标识残留。

### 0.2 技术栈与版本基线
| 类别 | 组件 | 版本 / 约束 |
| :--- | :--- | :--- |
| 运行时 | JDK | 17（`maven.compiler.release=17`） |
| 后端核心 | Spring Boot | `3.5.4` |
| ORM | MyBatis-Plus | `3.5.7`（`mybatis-plus-spring-boot3-starter`） |
| 缓存与分布式锁 | Redisson / Caffeine | Redisson `3.52.0` / Caffeine（Spring Boot 托管） |
| 消息队列 | Spring Kafka | Spring Boot 托管 |
| 分库分表 | ShardingSphere-JDBC | `5.3.2` + 显式锁定 `snakeyaml: 1.33` + `wave-sharding` `Representer` 兼容补丁 |
| 工具与文档 | Hutool / Fastjson2 / Knife4j / Lombok | Hutool `5.8.25`、Fastjson2 `2.0.9`（禁用 1.x）、Knife4j `4.3.0` |
| 可观测性 | Actuator + Micrometer Prometheus | Spring Boot 托管 |
| 前端工程 | Vue / Vite / Router / Pinia / Element Plus / Axios / json-bigint | Vue `3.5+`、Vite `6`、Router `4.5+`、Pinia `3` + `pinia-plugin-persistedstate`、Element Plus `2.9+`、Axios `1.8+`、`json-bigint` |

### 0.3 模块依赖拓扑（DAG）
```text
spot-wave (pom)
├── wave-common
├── wave-parameter                 -> wave-common
├── wave-sharding                  -> wave-common (含 SnakeYAML Representer 兼容补丁)
├── wave-id-generator-framework    -> wave-common
├── wave-redis-tool-framework (pom)
│   ├── wave-redis-common-framework -> wave-common
│   ├── wave-redis-framework        -> wave-redis-common-framework
│   └── wave-redis-rate-limit-framework -> wave-redis-framework
├── wave-redisson-framework (pom)
│   ├── wave-redisson-service-framework (pom)
│   │   ├── wave-redisson-common-framework       -> wave-common
│   │   ├── wave-service-lock-framework          -> wave-redisson-common-framework
│   │   ├── wave-repeat-execute-limit-framework  -> wave-redisson-common-framework, wave-redis-framework
│   │   └── wave-bloom-filter-framework          -> wave-redisson-common-framework
│   └── wave-service-delay-queue-framework       -> wave-redisson-common-framework
├── wave-mq-framework (pom)
│   ├── wave-mq-common-framework    -> wave-common
│   ├── wave-mq-producer-framework  -> wave-mq-common-framework
│   └── wave-mq-consumer-framework  -> wave-mq-common-framework, wave-redis-framework
└── wave-core-service              -> 汇总以上全部业务与基础框架模块
wave-web (独立 Vite + Vue 3 前端工程)
```

---

## Milestone 1：工程骨架与基础模块

### 目标与交付物
1. 初始化 Git 仓库与 `.gitignore`（屏蔽 `target/`、`node_modules/`、`.idea/`、`*.iml`、`dist/`、`*.log` 等）。
2. 根 `pom.xml`（`com.spotwave:spot-wave:1.0.0-SNAPSHOT`，`packaging: pom`）：
   - 声明 JDK 17、Spring Boot 3.5.4 BOM、MyBatis-Plus 3.5.7、Redisson 3.52.0、ShardingSphere-JDBC 5.3.2、显式锁定 `org.yaml:snakeyaml:1.33`、Hutool 5.8.25、Fastjson2 2.0.9、Knife4j 4.3.0、Lombok 与 Prometheus 依赖管理；
   - 配置 `maven-compiler-plugin`（`release=17` + Lombok annotationProcessor）与 `maven-surefire-plugin`。
3. `wave-common`：
   - 统一响应模型 `ApiResult<T>`（包含 `code`、`message`、`data`、`total`、`success`）；
   - 状态码枚举 `BaseCode`；
   - 8 个核心业务枚举：`OrderStatus`、`ReconciliationStatus`、`VoucherStatus`、`SubscribeStatus`、`LogType`、`BusinessType`、`StockUpdateType`、`SeckillOrderOperate`；
   - 自定义异常体系：`BaseException`、`ArgumentException`、`SpotWaveFrameException`；
   - 全局异常处理器：`GlobalExceptionHandler`；
   - 工具与常量：`SpringUtil`、`DateUtils`、`WaveConstants`、`LockKeyConstants`、`RepeatLimitConstants`。
4. `wave-parameter`：
   - 全部核心请求 DTO 与响应 VO：发券/改券/改库存、秒杀下单/取消/查单/订单路由、对账流水查询、到券订阅/批量订阅/订阅状态、开抢前 2 分钟延迟提醒、登录/注册/用户信息、商户/探店/评论/关注/滚动分页/Top 买家 VO。
5. `wave-sharding`：
   - 封装 `shardingsphere-jdbc-core:5.3.2`（显式排除冲突 YAML 依赖）；
   - 提供 `org.yaml.snakeyaml.representer.Representer` 兼容补丁（同时支持无参构造与 `DumperOptions` 构造，兼容 ShardingSphere 5.3.2 与 Spring Boot 3.5.4）；
   - 提供自定义分片辅助工具与单元测试，验证 `ShardingSphereYamlRepresenter` 与 Spring YAML 解析均正常无异常。

### 验收门禁
- `mvn test-compile` 全部通过，且 `wave-common`、`wave-parameter`、`wave-sharding` 单元测试通过。
- 建议 Commit：`feat(foundation): initialize SpotWave parent pom, wave-common, wave-parameter, and wave-sharding with SnakeYAML patch`

---

## Milestone 2：自研分布式基础框架

### 目标与交付物
1. `wave-id-generator-framework`：
   - Redis Lua 脚本 `lua/workAndDataCenterId.lua`（基于自增槽位原子分配 `workerId` `[0..31]` 与 `datacenterId` `[0..31]`）；
   - `SnowflakeIdGenerator`（标准 64 位雪花算法：41 位时间戳 + 5 位数据中心 + 5 位机器位 + 12 位序列号，支持时钟回拨容错保护）；
   - `WorkDataCenterId`、`WorkAndDataCenterIdHandler` 与 Spring Boot 自动装配（支持无 Redis 回退本地哈希初始化）。
2. `wave-redis-tool-framework`（3 个子模块）：
   - `wave-redis-common-framework`：Fastjson2 Redis 序列化器与基础自动装配；
   - `wave-redis-framework`：`RedisKeyManage`（统一 `spotwave:` 前缀强类型键目录）、`RedisKeyBuild`、`RedisCache`（KV/Hash/Set/ZSet/GEO/BitMap/HyperLogLog/Lua 统一操作封装）；
   - `wave-redis-rate-limit-framework`：
     - 3 份 Lua 脚本：`lua/rateLimitSliding.lua`（滑动窗口）、`lua/tokenBucket.lua`（令牌桶）、`lua/seckill_access_token.lua`（前置资格令牌签发与核销）；
     - 多维限流模型（`IP / USER / API / SHOP / ACTIVITY`）、VIP 优先配额、黑白名单、动态阈值配置源；
     - 扩展点 `RateLimitEventListener`、`RateLimitPenaltyPolicy`、`@WaveRateLimit` 注解切面与自动装配。
3. `wave-redisson-framework`（2 个二级目录、5 个能力子模块）：
   - `wave-redisson-service-framework`：
     - `wave-redisson-common-framework`：`LocalLockCache`（JVM 本地锁预过滤）、SpEL 动态 Key 解析器（`SpelLockKeyParser`）、`LockInfoHandleFactory`、`ServiceLockManager`；
     - `wave-service-lock-framework`：`@ServiceLock` 切面 + 编程式 `ServiceLockTool`，支持 `REENTRANT / FAIR / READ / WRITE` 4 类锁与 `LockTimeOutStrategy`（快速失败/持续等待/自定义回调）；
     - `wave-repeat-execute-limit-framework`：`@RepeatExecuteLimit` 分布式防重/幂等切面（本地锁预过滤 → Redisson 分布式锁 → Redis 幂等占位）；
     - `wave-bloom-filter-framework`：多业务布隆过滤器注册中心、配置属性与工厂自动装配；
   - `wave-service-delay-queue-framework`：
     - 基于 `IsolationRegionSelector` 的分区隔离 Redisson 延迟队列生产者/消费者框架与优雅启停管理。
4. `wave-mq-framework`（3 个子模块）：
   - `wave-mq-common-framework`：`MessageExtend<T>`（全局 UUID `messageId`、`businessKey`、时间戳、重试计数、来源主题与负载）；
   - `wave-mq-producer-framework`：`AbstractProducerHandler<T>`（`acks=all`、幂等生产、发送确认回调、指数退避重试）；
   - `wave-mq-consumer-framework`：`AbstractConsumerHandler<T>`（手动 ACK、基于 `messageId` 的消费幂等去重、受控异常重试与死信队列 `.dlq` 路由）。

### 验收门禁
- `mvn test` 全绿（覆盖 Snowflake 唯一性与并发单测、SpEL 锁 Key 解析单测、`LocalLockCache` 单测、限流维度/VIP 配额/黑白名单/惩罚策略单测、延迟队列分区选择单测、MQ 消息封装与重试/DLQ 路由单测）。
- 建议 Commit：`feat(framework): implement distributed ID, Redis rate-limit, Redisson locks/delay-queue, and Kafka MQ frameworks`

---

## Milestone 3：数据库分片设计与本地生活基础业务

### 目标与交付物
1. 数据库脚本（`sql/`）：
   - `sql/1_create_database.sql`：创建 `wave_0` 与 `wave_1`（`utf8mb4`）；
   - `sql/wave_0.sql` 与 `sql/wave_1.sql`：每库严格包含 **23 张物理表**（7 张广播表 + 8 组逻辑分片表 `_0`/`_1` 共 16 张物理表）及按分片规则精确落位的测试数据：
     - 7 张广播表：`tb_shop`、`tb_shop_type`、`tb_blog`、`tb_blog_comments`、`tb_follow`、`tb_sign`、`tb_rollback_failure_log`；
     - 8 组逻辑分片表：`tb_user`、`tb_user_info`（含 `level` 0–9）、`tb_user_phone`、`tb_voucher`、`tb_seckill_voucher`（含 `init_stock`、`allowed_levels`、`min_level`）、`tb_voucher_order`（含 `reconciliation_status`）、`tb_voucher_order_router`、`tb_voucher_reconcile_log`。
2. 核心配置：
   - `wave-core-service/src/main/resources/shardingsphere.yaml`：精确声明双数据源、7 张广播表与 8 组逻辑分片规则；
   - `wave-core-service/src/main/resources/application.yml`：端口、ShardingSphere 数据源、Redis/Redisson、Kafka、MyBatis-Plus、Actuator/Prometheus、Knife4j、布隆过滤器与延迟队列参数。
3. 认证与基础设施：
   - `UserHolder`、`RefreshTokenInterceptor` + `LoginInterceptor` 双拦截器 Token 自动续期；
   - 启动初始化器：`BloomFilterDataInit`、`CacheSyncAndCleanupInit`、`SeckillHotVoucherWarmupInit`。
4. 本地生活基础业务（实体、Mapper、Service、Controller）：
   - 用户模块：`UserService`、`UserInfoService`、`UserPhoneService`、`UserController`（短信验证码、手机号索引登录、注册、个人资料、BitMap 连续签到统计、HyperLogLog UV 统计）；
   - 商户模块：`ShopService`、`ShopTypeService`、`ShopController`、`ShopTypeController`（Caffeine → 布隆过滤器 → Redis/空值缓存 → DCL 锁重建 → 逻辑过期异步重建、GEO 附近商户检索）；
   - 探店与社交模块：`BlogService`、`BlogCommentsService`、`FollowService`、`BlogController`、`BlogCommentsController`、`FollowController`、`UploadController`、`TestController`（发布/分页、点赞与 ZSet TopN 点赞榜、关注/共同关注、Feed 流滚动分页）。

### 验收门禁
- `mvn test-compile` 通过 + 核心基础业务 Service 单元测试（登录续期、商户多级缓存与防穿透、签到连续天数、Feed 滚动分页、分片算法一致性）全部通过。
- 建议 Commit：`feat(core): add sharded SQL schemas, ShardingSphere config, and local lifestyle business services`

---

## Milestone 4：高并发秒杀全链路、一致性闭环与运营功能

### 目标与交付物
1. 秒杀与回滚 Lua 脚本：
   - `lua/seckillVoucher.lua`：使用 Redis `TIME` 校验活动时间窗、校验券状态与库存、校验一人一单（`SISMEMBER`），原子执行 `INCRBY -1` + `SADD` + 写入 `traceLog` Hash（`orderId/traceId/beforeQty/changeQty/afterQty/ts`）；
   - `lua/seckillVoucherRollBack.lua`：失效库存缓存、按 `SeckillOrderOperate` 回滚一人一单集合并补写回滚 `traceLog`。
2. 多级本地缓存与失效广播：
   - `SeckillVoucherLocalCache`（Caffeine，`maximumSize=10000`，依据优惠券 `endTime` 动态计算 `Expiry`）；
   - Kafka 缓存失效广播生产者、消费者与死信消费者（`spotwave-cache-invalidate` / `.dlq`）。
3. 高并发秒杀下单与一致性闭环：
   - 前置资格令牌（`seckill_access_token.lua`）+ 多维限流（令牌桶/滑动窗口）+ 会员等级准入校验（`allowed_levels` / `min_level`）；
   - `VoucherService`、`SeckillVoucherService`、`VoucherOrderService`、`VoucherOrderRouterService`、`VoucherReconcileLogService`、`VoucherController`、`VoucherOrderController`；
   - Kafka 秒杀异步下单生产者/消费者（原子写入分片订单 `tb_voucher_order` + 路由表 `tb_voucher_order_router` + 对账流水 `tb_voucher_reconcile_log`）；
   - 消费/落库失败触发 `seckillVoucherRollBack.lua`；回滚再次失败则持久化至 `tb_rollback_failure_log`（`RollbackFailureLogService`）并触发告警（`RollbackAlertService`）；
   - 定时对账任务（`ReconciliationTaskService`）：核对 Redis `traceLog` 与数据库订单/对账流水，自动检测单边账、漏单、取消未回补并执行补偿修复。
4. 运营扩展功能：
   - **店铺每日 Top 买家**（`ShopTopBuyerService`）：按 `shopId + yyyyMMdd` 维度使用 Redis `ZSet` 实时累加与 TopN 查询，自动配置 7–30 天 TTL 归档；
   - **售罄“到券提醒”订阅与自动发券唤醒**（`AutoIssueVoucherService`）：券售罄支持用户单次/批量订阅，商家补库或订单取消释放库存时自动唤醒队列并推进通知状态；
   - **开抢前 2 分钟延迟预通知**：通过分区隔离 Redisson 延迟队列（`SeckillReminderConsumerTask`）定向触达目标等级会员与店铺每日 Top 买家，内置幂等去重与发送频控。

### 验收门禁
- `mvn test` 全绿（含秒杀状态机、Lua 参数与返回码编排、回滚与失败日志告警、对账单边账修复、本地缓存动态过期、Top 买家与到券订阅通知、开抢前 2 分钟延迟提醒单测）。
- 建议 Commit：`feat(seckill): implement full seckill pipeline, reconciliation closure, rollback alerts, and operational growth features`

---

## Milestone 5：Vue 3 前端全量实现（`wave-web`）

### 目标与交付物
1. 工程配置：Vue `3.5+`、Vite `6`（含 `/api` 代理配置）、Vue Router `4.5+`、Pinia `3` + `pinia-plugin-persistedstate`、Element Plus `2.9+`、`@element-plus/icons-vue`、Axios `1.8+`、`json-bigint`。
2. 网络与状态底座：
   - `src/utils/request.js`：Axios 拦截器 + `json-bigint({ storeAsString: true })` 无损解析 64 位 Snowflake `Long` ID + Authorization Token 自动注入与统一错误提示；
   - `src/stores/user.js`：持久化登录态与会员等级管理；
   - `src/api/*`：完整封装用户、商户、优惠券与秒杀、订单与订阅、探店与评论、关注与上传接口。
3. 10 个核心业务页面与路由：
   - `/index`：发现首页（商户分类宫格、热门探店流、搜索与榜单入口）
   - `/login`：手机号短信验证码登录与密码登录
   - `/register`：新用户注册与初始等级引导
   - `/shopList`：分类商户列表、排序与附近距离（GEO）切换
   - `/shopDetail/:id?`：商户详情、秒杀/普通优惠券卡片、店铺每日 Top 买家榜、**抢购中弹窗轮询确认**、**售罄“到券提醒”订阅切换按钮**
   - `/blogDetail/:id?`：探店笔记详情、点赞与 TopN 点赞头像墙、关注作者、评论发布与列表
   - `/blogEdit`：发布探店笔记（图片上传、关联商户、富内容表单）
   - `/InfoHtml`：个人中心（资料卡、连续签到统计、我的订单列表与**取消订单**、我的笔记、关注/粉丝、关注 Feed 流、我的到券订阅）
   - `/InfoEdit`：个人资料编辑（昵称、头像、简介、城市、生日、性别）
   - `/InfoOther/:id?`：他人主页（对方笔记、关注/取关、共同关注列表）

### 验收门禁
- `npm install && npm run build` 零报错产出 `dist/`。
- 建议 Commit：`feat(web): build SpotWave Vue 3 frontend with 10 pages, bigint precision handling, and seckill polling UX`

---

## Milestone 6：收尾联调文档与全局纯净度验收

### 目标与交付物
1. 根目录 `README.md`：
   - 项目介绍与技术栈版本表；
   - SpotWave 系统全景 Mermaid 架构图；
   - 高并发秒杀与异步一致性闭环 Mermaid 时序图；
   - 双库 23 表分片路由规则速查表；
   - 本地环境依赖（MySQL / Redis / Kafka）、初始化 SQL、前后端启动与核心链路验证步骤；
   - 压测与可观测性（Actuator / Prometheus）说明。
2. 全局质量与纯净度扫描：
   - 扫描全仓库，确认零 `TODO` / `FIXME`、零空方法体、零第三方教程或开源项目命名残留；
   - 全量复验后端 `mvn test` 与前端 `npm run build` 双绿；
   - 输出完整目录树、验收结果汇总与 Git 提交建议。

### 验收门禁
- 全局扫描 0 违规命中 + `mvn test` 全绿 + `npm run build` 零报错。
- 建议 Commit：`docs: add SpotWave architecture README and complete final clean-room audit`
