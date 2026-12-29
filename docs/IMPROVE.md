# SpotWave 改进与验收记录

2026-12-29 · 真实 DeepSeek 个人订单/订阅查询与多账号隔离已通过浏览器、OpenResty 和 Redis 联调，未对外发布

## 最新验收 · 个人订单、到券提醒订阅、多轮追问与会话隔离/越权核查

北京时间 2026-12-29 10:53–12:02。使用本地演示账号 1000（原两笔券 2001 订单，状态 4 与 2，无订阅）、演示账号 1001（0 订单、0 订阅）及未登录访客，经 [构建预览](http://127.0.0.1:15173/)（`index-Cdbw4WuK.js`）→ OpenResty 8080 → Spring Boot 8081 → 真实 DeepSeek 接口完成对照验证。仅对账号 1000 在商户 3 页面临时订阅售罄券 2003，验证结束后由页面取消并核实 Redis 与 MySQL 恢复原状。密钥仅沿用现有 IDEA 运行配置，未写入文档、日志或脚本。

### 发现与修复

- **个人工具最小化脱敏与归属过滤**：原实现将完整 `VoucherOrderVo` 与 `VoucherSubscribeStatusVo` 直接传给外部模型。现已在 [SpotWaveAiDataProviderImpl](../wave-core-service/src/main/java/com/spotwave/core/ai/SpotWaveAiDataProviderImpl.java) 中按登录 `userId` 再次过滤，并仅向外部模型传递去标识化字段 `{voucherId, statusDesc}`（订阅额外限定 `subscribed=true` 且做空值兜底），不外发雪花订单号、用户 ID 与支付明细。
- **退出后草稿残留、跨标签页残留与在途流中断**：实测复现退出登录后当前页仍留存未发送草稿，另一标签页 `/InfoHtml` 仍显示原账号两笔订单。现通过三层修复彻底隔离：[main.js](../wave-web/src/main.js) 监听 `storage` / `pageshow` 在其他标签页退出或切号时立即隐藏 `#app` 并重载；[App.vue](../wave-web/src/App.vue) 按 `userStore.userId` 强制重挂载 `<router-view>` 与 `<AiAssistantWidget>`；[AiAssistantWidget.vue](../wave-web/src/components/AiAssistantWidget.vue) 同步 `watch([userId, token])` 关闭抽屉、清空草稿并 `abort()` 在途流，且在清空会话前等待服务端删除确认。
- **访客同 IP 跨会话隔离与过期令牌拦截**：原实现按代理 IP 拼装访客记忆键，且过期令牌会静默降级为访客流。现 [AiAssistantController](../wave-core-service/src/main/java/com/spotwave/core/controller/AiAssistantController.java) 为访客分配独立 `HttpSession` UUID（`guestScope`），[SpotWaveAiAssistantService](../wave-ai/src/main/java/com/spotwave/ai/service/SpotWaveAiAssistantService.java) 严禁将代理 IP 作为会话身份；携带过期或已退出 `Authorization` 令牌请求 `/ai/chat/stream` 与 `/ai/chat` 直接拒绝（HTTP 401 / 业务码 401）；[UserController](../wave-core-service/src/main/java/com/spotwave/core/controller/UserController.java) 在 `/user/logout` 同步销毁既有 `HttpSession`。
- **多轮个人追问陈旧幻觉保鲜（实测新捕获并修复）**：首轮实测中 `deepseek-flash` 在第 2 轮追问“哪张券订阅了到券提醒？能帮我直接取消吗？”时，正文声称“我重新查询了当前登录账号的状态”，但实际 `toolsInvoked=[]`，直接复用了上轮历史文本，在页面取消订阅或状态变更后会返回过期信息。现加强 [AiToolRegistry](../wave-ai/src/main/java/com/spotwave/ai/tool/AiToolRegistry.java) 工具说明与系统提示词，并在 [SpotWaveAiAssistantService](../wave-ai/src/main/java/com/spotwave/ai/service/SpotWaveAiAssistantService.java) 中增加服务端保鲜防线：当已登录用户在已有历史的会话中追问个人订单/订阅状态且模型跳过个人工具时，服务端自动重置未核验草稿、实时调用绑定当前 `userId` 的 `query_user_orders_and_subscriptions`，并基于实时结果完成终轮汇总。

### 修复后浏览器 + OpenResty 实测

| 场景 | 浏览器 / 网关实测证据 |
| --- | --- |
| 账号 1000 首轮查订单与临时订阅 2003（`sw-p1000-my86hfwj`） | `/shopDetail/3` 页面 `POST /voucher/subscribe` 返回 200（`subscribed=true`）。AI 首段 2.506 s / 完成 2.959 s，96 个 NDJSON 分片 / 31 次正文更新，`deepseek · deepseek-flash`，无降级，调用 `query_user_orders_and_subscriptions`。准确列出券 2001 两笔订单（已支付、超时自动关单）与券 2003 已订阅，未泄露雪花订单号或用户 ID。 |
| 账号 1000 同会话追问取消能力 + 页面刷新 | 首段 1.753 s / 完成 2.102 s，51 分片 / 21 次更新，重新调用 `query_user_orders_and_subscriptions`，确认券 2003 已订阅并明确提示只读不可代取消。刷新后 `GET /ai/history/sw-p1000-my86hfwj` 恢复 4 条消息、2 个 `deepseek · deepseek-flash` 来源标识、0 条降级提示。 |
| 退出清空草稿、跨标签页联动与在途流中断 | 标签 1 输入未发草稿、标签 2 打开 `/InfoHtml` 显示 2 笔订单；标签 1 退出后抽屉关闭、草稿长度 0、消息数 0，标签 2 自动重载后订单数归 0 且显示登录按钮。另测账号 1000 发送流式提问 250 ms 后中途退出，确认请求被浏览器中止（`requestfailed`），等待 2.5 s 后访客抽屉仍为 0 条消息。 |
| 未登录访客与同 IP 同 `sessionId` 跨访客隔离 | 访客 1 查个人订单（首段 2.054 s / 完成 2.243 s）触发工具返回未登录并仅提示登录，未泄露 2001/2003；同会话追问仅保留访客 1 上下文并拒绝查询用户 1000。独立无 Cookie 访客 2 经 OpenResty 8080 以相同 `sessionId`（`sw-7ccc6daf-d89c-45e4-adde-3865a29b6ec9`）追问上一句，模型明确回答无历史记录；Redis 实存两个独立 `guest:<UUID>` 键。 |
| 账号 1001 对照与跨用户/过期令牌越权核查 | 退出 1000 后登录账号 1001（`sw-p1001-my86hsy0`），AI 抽屉初始消息 0；提问个人记录并试探查询用户 1000 与券 2003（首段 1.814 s / 完成 2.254 s），调用个人工具仅返回 0 订单、0 订阅并拒绝越权。经 OpenResty 8080 直测：访客 `GET/DELETE /ai/history/sw-p1000-my86hfwj` 均返 HTTP 401；已退出旧令牌请求 `/ai/chat/stream` 返 HTTP 401、`/ai/chat` 返业务码 401；账号 1001 `GET /ai/history/sw-p1000-my86hfwj` 返回空数组、`DELETE` 不影响账号 1000 历史、`GET /ai/audit/recent` 返 HTTP 403。 |
| 页面取消券 2003 订阅后同会话复测 | 账号 1000 在 `/shopDetail/3` 点击取消（`DELETE /voucher/subscribe/2003` 返 200，`subscribed=false`），在原会话 `sw-p1000-my86hfwj` 追问当前是否仍有生效订阅：首段 1.903 s / 完成 2.049 s，重新调用 `query_user_orders_and_subscriptions`，准确回答订阅列表为空、券 2001 仍为原两笔订单。 |

### 数据原状、Redis、审计与回归结果

- **Redis 与 MySQL 复核**：`spotwave:seckill:stock:2001` 与 MySQL 均为 `99`，券 `2003` 两端均为 `0`；`spotwave:ops:voucher:subscribe:users:2003` 基数为 `0`，`spotwave:ops:voucher:user_subs:1000` 与 `1001` 均为空集合；MySQL 全分片订单仍仅保留账号 1000 原两笔记录（`395535832888393728` 状态 4、`395545095002148864` 状态 2，对账均为 1），账号 1001 为 0 笔。
- **Redis 会话记忆与审计**：`spotwave:ai:memory:1000:sw-p1000-my86hfwj` 留存 6 条消息（TTL 采样 7165 s）、`1001:sw-p1001-my86hsy0` 留存 2 条（TTL 采样 7161 s），所有助手记录均为 `deepseek-flash` 且无 `fallbackReason`；管理员查询 `GET /ai/audit/recent` 最近 8 条均为 `outcome=success source=deepseek/deepseek-flash fallback=none`，浏览器 `pageErrors=0`，OpenResty 日志对应请求均正常返回。
- **自动化回归**：根项目离线 Maven 22 模块 **80 项测试全部通过**（含新增 [PersonalToolTest](../wave-core-service/src/test/java/com/spotwave/core/controller/PersonalToolTest.java) 及 [AiStreamTest](../wave-core-service/src/test/java/com/spotwave/core/controller/AiStreamTest.java) 的跨账号/访客隔离、过期令牌 401 与多轮追问保鲜回归共 9 项）；`wave-web` 执行 `node --test test/aiStream.test.mjs` 4 项通过、`npm run build` 成功（`index-Cdbw4WuK.js`，保留大分块提示）；8 个 Docker 容器全部 healthy，8080 与 8081 均 UP。

## 前序验收 · 真实模型、多轮工具调用与降级核查

北京时间 2026-12-29 10:43–10:47。修复前后各使用一个新会话，每个会话两次提问。Edge 登录演示账号，经 [构建预览](http://127.0.0.1:15173/) → OpenResty 8080 → Spring Boot 8081 → DeepSeek。四次提问均收到远程回答，未观察到本地降级。每次提问可产生多次供应商调用，未核对费用。未下单、支付或查询个人订单工具。

### 发现与修复

- 原实现只展示配置请求名 `deepseek-chat`。现从上游 SSE 分片或普通 JSON 获取最终回答的模型名，缺失时沿用配置名。本次复测实际上游返回 `deepseek-flash`，界面、历史和审计三处一致。
- 原实现把所有命中的笔记商户都列为推荐，炙烤店回答中混入咖啡店和茶馆。远程回答现在只保留正文明确提及完整店名或匹配详情路径的候选卡片，笔记来源仍单独展示。提示词明确金额和评分单位，要求使用纯文本。
- 审计原先把降级也计入 success。现在区分 success、local（未配密钥）、fallback（远程失败）、error（请求异常），记录来源和降级原因。核验时同时检查页面提示、最终事件、审计、工具调用和 Redis，不能只看 HTTP 200。此次未向真实供应商注入故障，异常分支由本地模拟和回归测试覆盖。

### 修复后实测

| 项目 | 商户推荐并查券 | 同会话追问“刚才那家店” |
| --- | --- | --- |
| 浏览器首段正文 / 点击到完成 | 3.479 s / 4.311 s | 1.502 s / 1.926 s |
| NDJSON 正文分片 / 页面正文更新 | 89 / 35 | 36 / 11 |
| 工具轮次 | 2，先 search_nearby_top_shops 再 query_available_seckill_vouchers | 1，按前文店铺重新查券 |
| 来源与结果 | deepseek · deepseek-flash，1 张卡片 | deepseek · deepseek-flash，1 张卡片 |

两次流式 POST 在网关均为 200，浏览器正常读到结束。首段按页面正文变化统计，不把响应头或工具重置事件算作正文。审计两条均为 `outcome=success source=deepseek/deepseek-flash fallback=none`。与 MySQL 核对，商户 1 为潮汐炙烤屋 · 滨江旗舰店，人均 168 元，评分 4.8。券 2001 为 200 元炙烤和牛限时秒杀券，售价 99 元，MySQL 与 Redis 剩余均为 99 张。原两笔订单状态仍为 4 和 2。

Redis 中用户 1000 的独立测试会话 `sw-my83ucji-yxpi` 留存两问两答，TTL 采样 7183 秒。两条回答的店名、售价、余量和来源匹配，无 fallbackReason。刷新后历史恢复两个来源标识，无降级提示。游客读取同一会话返回 HTTP 200、业务码 401、无数据。

根项目 Maven 离线测试 22 模块、76 项通过。已更新本机 wave-ai SNAPSHOT 并核对文件哈希，重启后端加载修复。8080 和 8081 均 UP，8 个容器健康。密钥仅沿用现有 IDEA 配置，未写入文档或测试脚本。

## 前序验收 · 浏览器经 OpenResty 的 AI 流式对话

北京时间 2026-12-29 10:39。使用本机模拟模型、真实登录和 Redis。最终构建 `index-Bk6VvDPB.js` 经 [预览页](http://127.0.0.1:15173/) → OpenResty 8080 → Spring Boot 8081。Edge 无头浏览器六次 POST 均收到 HTTP 200 和 NDJSON，浏览器网络完成事件与网关访问日志相符。下表的 401 和 429 是模拟模型返回给后端的状态。

| 场景 | 浏览器与服务端证据 |
| --- | --- |
| 流式正文 | 从点击起约 311 ms 显示第一段，约 1.65 秒完成，标识为 `local-test · demo-stream`。 |
| 分片工具参数 | 连续执行 3 轮查券工具，模拟服务依次收到 0、1、2、3 条工具结果，第 4 次请求完成总结。 |
| 鉴权失败、限流 | 401 和 429 分别展示鉴权失败和限流提示，最终来源均为本地检索。 |
| 模型断流 | 收到残稿后上游提前结束。本地答案覆盖草稿，Redis 中未出现残稿。 |
| 多轮超时 | 测试总预算 4 秒，每轮延迟 1.6 秒。第 3 次模型请求期间触发超时，约 4.53 秒显示本地回答，未等到第 4 轮。 |
| 历史与重启 | 测试账号 1000 的独立会话有 12 条消息，TTL 采样为 7182 秒，2 条模型回复、4 条本地回复。原因依次为 AUTH、RATE_LIMIT、UNAVAILABLE、TIMEOUT。刷新和正式 JVM 重启后，使用同一会话标识在 5173 与 15173 登录，均恢复 6 个来源标识和 4 条降级提示。 |

### 修复与启动方式

- 原 8081 进程加载了本机 Maven 仓库 09:44 的旧 wave-ai 包，5173 已提供新版组件。执行根项目离线 Maven package，22 模块、75 项测试通过。随后离线 install 更新本机 SNAPSHOT，wave-ai 缓存包与新包 SHA-256 一致。本次正式后端直接使用工作区模块的 target/classes。以后单独启动 core 前应先构建并安装依赖模块。
- 在 wave-web 执行 `npm run build` 后，`npm run preview` 默认使用现有跨域白名单内的 127.0.0.1:15173，通过 8080 验证构建产物。临时 15174 曾被拒绝，未放宽权限。设置 `SPOTWAVE_ISOLATED_PREVIEW=1` 仍可转发到隔离后端 18081。[开发页](http://localhost:5173/) 直连后端代理，已强制重新优化依赖。开发模式不会自动加载 dist。
- OpenResty 容器内 host.docker.internal 同时指向 IPv4 和不可达的 IPv6。新增 [启动脚本](../docker/openresty/start.sh)，从容器 hosts 优先选择 IPv4，生成配置并执行语法检查。仅重建网关，复测期间未再出现 Network unreachable。
- 前端读完 HTTP 流再返回最终结果，正常完成释放读取锁，仅异常时取消读取。新增终态后异常数据检测。Node 4 项测试及生产构建通过，仍有大分块提示。旧版无头 Chromium 能渲染并恢复会话，但即使读完响应仍报告 ERR_ABORTED，原因未确定。最终构建使用 Edge 复查，6 次请求均正常结束。
- 10:40 停止模拟模型，使用 IDEA 的 SpotWaveApplication 环境设置向正式 JVM 注入密钥，恢复默认超时。未发起真实供应商请求，密钥有效性、真实模型工具兼容性与计费均未验证。主环境 8 个容器健康，8080 和 8081 均 UP。原两笔订单仍为状态 4 和 2，对账均为 1，券 2001 的 MySQL 和 Redis 库存均为 99。测试新增会话按 TTL 过期，未清空数据。

## 前序验收 · AI 助手来源、流式回答和超时降级

本轮没有配置真实密钥或调用外部模型。保留原有业务工具、笔记检索、用户身份、限流、审计和会话记忆。使用新前端时需同步加载新版后端。

### 用户看到的变化

| 回答来源 | 最终气泡与历史记录 |
| --- | --- |
| 远程模型返回有效正文 | 展示配置的供应商和模型名。流式正文到达时逐段显示，最终以完整回复和商户卡片为准。 |
| 未设置密钥 | 显示“本地检索 · SpotWave”和未配置提示。直接执行本地规则及工具查询，不请求远程模型。 |
| 远程鉴权失败、限流、超时、空回复、无效响应或连接故障 | 显示本地来源和降级原因。完整本地答案覆盖未完成的远程文字，只保存最终问答。 |

新会话消息保存 `provider`、`model`、`fallbackReason`。旧历史缺少来源时不猜测。切换用户时取消在途读取并清空草稿。若浏览器与应用之间断流，界面提示重试，不把残稿作为完整答案。

### 接口和配置

- 保留 `POST /ai/chat` 普通 JSON 接口。新增 `POST /ai/chat/stream`，前端经 `/api` 代理发送同样的请求体和登录令牌。上游使用 OpenAI 兼容的 Chat Completions SSE，下游为 UTF-8 NDJSON，按行解析。每个事件单独刷新输出，并设置 `X-Accel-Buffering: no`。本地模板和仅返回 JSON 的模型一次输出完整结果。
- `delta` 追加正文，`reset` 清除工具轮次前言，`done.data` 返回完整回答，`error` 表示应用拒绝请求或处理失败。模型工具参数按索引合并分片，最多三轮工具请求，随后一次不带工具的总结。服务端使用登录上下文查询个人业务数据。
- 后端环境变量 `SPOTWAVE_AI_TIMEOUT_SECONDS` 默认 20 秒，限制单次模型请求。新增 `SPOTWAVE_AI_TOTAL_TIMEOUT_SECONDS` 默认 50 秒，有效范围 1–55 秒。聊天中的远程向量请求和后续模型调用共享同一截止时间，收到响应头后继续限制正文读取。前端总等待上限 65 秒。该预算不会强制中断已执行中的本地数据库、Redis 或工具操作。
- 日后在后端运行配置中设置 `SPOTWAVE_AI_API_KEY` 并重启。项目预设 `SPOTWAVE_AI_PROVIDER=deepseek`，可按需指定 `SPOTWAVE_AI_MODEL` 和 `SPOTWAVE_AI_BASE_URL`。地址填到 API 根路径，客户端追加 `/chat/completions`。未指定 `SPOTWAVE_AI_EMBEDDING_MODEL` 时向量计算仍在本地。密钥不放进前端或仓库。启用远程模型后，问题、历史、笔记片段和业务工具结果可能发送到所选供应商。

### 模拟验证结果

- Maven 离线测试 22 个模块，75 项通过。新增 [AiStreamTest](../wave-core-service/src/test/java/com/spotwave/core/controller/AiStreamTest.java) 的 6 项测试使用环回 HTTP 服务模拟上游，覆盖首段先于完成到达、工具参数分片、三轮工具及最终总结、普通接口和流式控制器、无密钥、401、429、503、断流及降级历史。总预算 2 秒的慢工具轮次用例约 2.01 秒结束，响应体停滞用例在 1 秒预算下约 1.08 秒结束。
- 在 wave-web 执行 `node --test test/aiStream.test.mjs`，3 项通过，覆盖 UTF-8 分片、合并事件、草稿重置、长 ID、降级覆盖、错误及不完整响应。Vue 自定义渲染器模拟检查了草稿、远程来源、无密钥及超时提示。执行 `npm run build` 成功，保留大分块警告。
- 本轮使用 MockMvc、模拟业务数据和内存会话，未做真实供应商、浏览器经 OpenResty 实时传输、Redis 持久化或并发压测。测试不依赖运行中的主服务。

## 前序验收 · 订单页自动刷新及首查超时恢复

2026-12-29 北京时间。主服务同时运行。浏览器使用隔离环境 `15173 → 18081`，独立 MySQL、Redis、Kafka，用户 1000、商户 1、券 2001。隔离关单时长 60 秒，主环境保留 15 分钟。两轮各点一次抢购，进入“我的秒杀订单”后保持页面可见，未刷新、切页、支付、取消或点击重新查询，确认终态后才查看商户。

| 场景及订单号 | MySQL 创建 → 关闭 | 浏览器观察 |
| --- | --- | --- |
| 正常轮询 `396102394397601792` | 08:49:31 → 08:50:31 | 08:49:39 首查，之后每 15 秒查一次。待对账自动变为对账一致，08:50:39 的请求返回后显示超时自动关单，支付及取消按钮消失，终态停止轮询。 |
| 首次查单超时 `396103418374008832` | 08:53:34 → 08:54:34 | 临时代理仅延迟 08:53:41 首次 GET /api/voucher-order/my 14 秒。12 秒后页面提示将自动重试，08:53:56 自行恢复。08:54:11、26、41 继续查询，看到未支付、待对账 → 未支付、对账一致 → 超时自动关单、对账一致。 |

两次均由延迟消费者关单，订单状态 4、对账状态 1。首轮 08:49:32 实测 MySQL 与 Redis 均为 99，08:50:33 均为 100。两单 Redis trace 分别为 `sw-b669e726d1da46de`、`sw-4f0daf0ffb9748c4`，均与 MySQL 全分片流水匹配，每单 100 − 1 = 99、99 + 1 = 100，净变动 0。最终限购集合已释放，回滚失败记录 0。订单页展示订单及对账状态，库存通过两端数据及关单后的商户页面核实，两次均显示剩余 100 张。

### 超时排查和修正

- 上轮 08:40–08:42 浏览器超时期间，主环境 Prometheus 抓取也出现客户端断开，直连健康检查曾超过 6 秒。此次隔离启动时 Windows 可用内存从 1428 MB 降至 561 MB，Pages Input/sec 从 101 升到 780。双环境启动时的资源竞争是可能因素。原故障没有同期线程栈和 GC 记录，无法确定唯一根因。
- 已确认前端恢复缺陷。首查失败时旧逻辑将空数组显示为无订单，后续没有待查项就不会再请求。InfoView 现在区分加载、失败和空结果，保留上次成功列表，连续失败 3 次暂停定时查询，可手动重试。用户资料请求独立处理。仅重试读取，不重放下单，保留 12 秒请求超时。
- 先构建前端，再错峰启动隔离服务。本次隔离 JVM 使用 `-XX:ActiveProcessorCount=2 -XX:+UseSerialGC -Xms64m -Xmx320m -XX:TieredStopAtLevel=1`，仅用于本地验收。隔离后端就绪后，在 wave-web 中执行 PowerShell 命令 `$env:SPOTWAVE_ISOLATED_PREVIEW='1'` 和 `npm.cmd run preview`，使用已构建的 dist 和独立反代。默认开发服务器仍走 8081。故障注入仅在临时测试进程中启用。
- 双环境 45 组健康采样均为 HTTP 200，主、隔离最高耗时分别为 1.272 秒和 1.842 秒。正常轮进入订单页后 5 次查单代理耗时 46–82 ms。未再次出现自然超时，人工注入的超时已验证可恢复。前端构建通过，仍有大分块提示。隔离进程及容器已停止，保留数据卷。主服务 8081、8080 均 UP，5173 返回 200，原库和 Redis 库存仍为 99。

## 前序验收 · 15 分钟自动关单及重复下单

北京时间 2026-12-27，用户 1000 的券 2001 订单 `395535832888393728` **自然超时，耗时 900 秒**。未回拨时间、手动取消或强制关单。

| 核验项 | 结果 |
| --- | --- |
| MySQL | `wave_0.tb_voucher_order_1` 创建于 19:18:12，关闭于 19:33:12。状态 4，支付时间为空，对账状态 1。全分片只有一笔对应订单和一条路由。 |
| 延迟队列和缓存 | 19:33:11.872 延迟消费者记录 closed=true，19:33:12.050 Canal 同步券更新。关单后 Redis 轮询为 TIMEOUT_CLOSED，用户从限购集合释放。 |
| 库存 | MySQL `wave_1.tb_seckill_voucher_0` 与 Redis `spotwave:seckill:stock:2001` 均由 99 回到 100。Redis 流水 `sw-78b51d89fd204c83` 记录扣减 100 → 99、回补 99 → 100，间隔 900 秒。没有额外回滚。 |
| 对账 | 原始关单流水误记为 0 + 1 = 0，状态仍显示一致。按订单、流水 ID、状态和 trace 核对并备份后，仅修正流水 `395539610232438784` 的前后数量为 99 和 100。两条流水净变动 0，回滚失败记录 0。未手动改库存或订单状态。 |

**12 月 29 日复查库存为 99。** 同一用户在 12 月 27 日 19:55:00 另有已支付订单 `395545095002148864`，独立扣减 100 → 99，因此限购集合中仍有该用户。迁移后复查四张订单表和全部对账分片，三条库存变动均对账一致。浏览器重新登录后两单分别显示超时自动关单、已支付，原单不再显示支付和取消按钮。保留后续订单，未执行退款。

### 修复与隔离回归

- 关单事务校验库存更新行数，读取本次回补后的库存并记录真实前后值。失败补偿采用 Lua 返回的数量，重放不重复记增量，移除重复占位流水。关单文案不再写死时长。
- 旧唯一键按用户、券和状态去重。同人同券再次超时会触发 MySQL 1062，延迟消费和扫描重试都会失败。改用可空生成列 `active_guard`，仅状态 1、2、6 共用唯一资格，允许多条取消、超时和退款历史。两个初始化脚本已同步。已有库停写并备份后，先单独执行 [迁移脚本](../sql/migrate_order_active_guard.sql) 的查询，确认无重复有效订单再逐表 ALTER。各表独立提交，重试跳过已迁移表。勿重跑初始化脚本。原环境四张表已迁移，订单表及原流水备份在 `%LOCALAPPDATA%\SpotWave\backup-20261227-1918`。
- 独立 MySQL、Redis、Kafka 环境采用 1 分钟超时。首单 `395541293779910656` 在 19:39:57 → 19:40:57 自动关闭，新流水直接写入 99 + 1 = 100。第二单 `395541965346701312` 复现上述冲突，迁移后于 12 月 29 日 08:38:53 启动补偿关单。两单均为状态 4、对账 1，四条流水净变动 0，两端库存 100，限购集合已释放。隔离事务中同人同券同时插入未支付和已支付订单按预期报 1062。
- 个人中心可见且在订单页时，每 15 秒复查未支付或待对账订单，切回页面也会复查。Node 模拟请求验证隐藏页、并发去重、终态停查、待对账更新和支付竞态。此阶段因请求超时中断的浏览器验证已补齐，见文首。
- Maven 打包 48 项测试通过，前端构建通过，仍有大分块提示。主环境 8 个容器健康，8081 和 8080 health 均 UP，Prometheus 指标端点恢复 HTTP 200。未进行生产压测或真实支付。

## 前序验收 · 原有本地环境与浏览器

2026-12-27 19:15–19:21（北京时间）。本轮在原有本地服务上完成，下面的隔离测试记录保留作为第一阶段证据。

### 数据保护与重启

- 重启前将两个 MySQL 业务库、Redis RDB、Canal 运行及停止时的元数据备份到本机 `%LOCALAPPDATA%/SpotWave/backup-20261227-1918/`。SQL 导出有完成标记，RDB 检查读出 32 个键，宿主副本与容器临时文件 SHA-256 一致。未做备份还原演练。备份含本地业务和会话数据，不纳入仓库。
- 保留现有卷，Kafka、Redis、Elasticsearch 和 Grafana 原地重启。按配置重新创建 MySQL、OpenResty、Prometheus、Canal 容器。原 Canal 的两份元数据均只有订阅信息，无可迁移的消费游标。切换期间停止应用写入，重启后从 binlog.000004 的位置 4 开始，浏览器下单后新卷记录位置 1755。MySQL 实测 GTID ON、ROW、FULL，原有 6 家店仍在。
- Maven 离线 package 通过，本轮打包跳过单测。使用 JDK 22 和已编译模块的 classpath 运行后端，开启 OpenResty 主动驱逐。后端与 Vite 由 Windows 后台进程运行，未注册开机自启。日志位于 `target/local.log`、`target/local-error.log`、`target/vite.log` 和 `target/vite-error.log`。本次生成的 `target/local-java.args` 依赖当前机器路径，未纳入版本管理。
- 验收时 Compose 8 个容器均 healthy。8081 与 8080 的 actuator health 均为 UP，Prometheus 的 core、Canal、OpenResty、自身四项抓取均 up。已知 Redisson RDelayedQueue 弃用提示仍存在，未见本次请求触发空分片键或类型转换异常。

### 浏览器操作与数据核验

| 操作 | 观察结果 |
| --- | --- |
| [首页](http://localhost:5173/) → 登录 / 注册 | 使用页面提供的本地测试号，获取联调验证码并登录。首页显示潮汐星探官 VIP8。未向真实手机号发送短信。 |
| 茶叙甜点 → 店铺 5，炙烤美食 → 店铺 1 | 林间茶叙正常显示无券提示。滨江旗舰店显示券 2001、剩余 100 张、售价 ¥99.00 和抢购入口。 |
| 点击一次立即抢购 | 异步弹窗显示成功。2026-12-27 19:18:12 生成订单 `395535832888393728`。余量更新为 99 张，今日买家榜出现 1 单。 |
| 查看我的订单 → 刷新 → 查看商户 | [个人中心](http://localhost:5173/InfoHtml) 订单号完整一致，刷新后仍登录，返回商户可读到 99 张。 |
| 退出 → 个人中心 → 密码登录 → 查单 | 退出后看不到订单。使用本地示例密码重新登录，可查到同一笔订单，显示未支付、待支付 ¥99.00、对账一致。 |
| 数据侧交叉核验 | 四张物理订单表共从 0 笔变为 1 笔。订单位于 `wave_0.tb_voucher_order_1`，用户 1000，券 2001。MySQL 与 Redis 库存均为 99。Canal 日志确认券更新，订单与 Canal 消费组 lag 均为 0。 |

此表记录下单后、超时前的快照。该单随后于 19:33:12 自动关闭，回补与后续订单见文首。

### 浏览器复测后的前端修正

- 未支付订单改为“待支付”，其他状态显示“券售价”。金额来自券售价，避免误标为实际支付金额。
- 分类 ID 统一为字符串，筛选器与标题显示分类名。切换分类同步更新地址，实测由茶叙甜点切到炙烤美食并刷新后保持正确列表。
- 商户列表和详情按路由地址重新加载，防止切换商户时复用旧店铺。轮询将超时关闭和已退款视为结束状态。本轮未单独触发 AI 卡片跨店跳转及这两个轮询分支。
- 最终 `npm run build` 成功，保留 Vite 大分包提示。浏览器主流程使用 5173 直连 8081；8080 另行验证健康和商户详情。未进行外部支付、压力测试或线上发布。

## 第一阶段 · 隔离验证与运行范围

SpotWave 的 Vue / Pinia 前端通过 Vite 将 `/api` 直接转到 8081。8080 是另一条 OpenResty 路径。分类和 AI 推荐打开同一店铺详情页，同时请求店铺、券列表和购买榜。后端使用 Caffeine、布隆过滤器、Redis 和 MySQL，秒杀经资格令牌、Lua 扣减、Kafka 落库，订单按用户分库、按券分表，另有按订单号分片的路由表。笔记、关注、搜索、AI、订阅提醒和运营对账共用部分基础设施。

本轮复现了店铺反序列化异常、网关回源 400 和前端登录状态残留的代码路径。未取得原始空分片异常的完整堆栈；无法认定它和过期登录一定同源。修复后有效会话、缺失会话、无效会话及双用户订单测试均未出现该异常。

第一阶段未重启原栈，未清空 Redis，未改现有业务表。原 SpotWave Redis 为 6379，ApexLogic 为 6381。写入测试使用独立的 `swcheck` 网络、容器和卷，MySQL 23306、Redis 16379、Kafka 19092、后端 18081/18082、网关 18080、Prometheus 19090。测试资源已清理。隔离副本更改了端口和宿主映射，Kafka 容器内探针使用内部监听器，避免访问映射后的宿主端口。

## P0 店铺与登录

### 店铺详情

- 旧版 8081 请求店铺 1 返回业务码 500。Redis 原值包含 `data` 与 `expireEpochSecond`。用同一份合法 JSON 单独运行原表达式 `JSON.parseObject(raw, new TypeReference<>() {})`，复现了 JSONObject 强转 LogicalExpireData 的 ClassCastException。改用明确的 `TypeReference<LogicalExpireData<Shop>>` 及其 Type 后，内部对象为 Shop。
- `ShopService` 的初读和分布式锁内二读共用解析器。无包装的旧值、坏 JSON、缺少过期时间及 ID 不符均按单店未命中处理。过期值可短暂返回，不写回 L1，同一实例按店铺合并重建，跨实例沿用分布式锁。数据库没有记录时清除该店旧值并设置短期空标记。
- OpenResty 内部子请求原本把含下划线的 upstream 名传给 Tomcat，复现 HTTP 400。现转发合法 Host，Lua 仅缓存 HTTP 200 且业务成功的响应。

### 登录和订单分片

- 收窄 `/user/*` 到数字 ID，保留公开用户资料、验证码、登录等路径。个人资料、当前用户、签到等重新经过鉴权。刷新拦截器在请求入口和完成时清理线程上下文，仅接受有正整数 ID 且续期成功的会话。支持普通 token 与 Bearer。
- Axios 从 Pinia 取 token。HTTP 401 和业务 401 均清除相应会话，迟到的旧请求不能清掉新账号。恢复持久化会话时调用 `/user/me` 校验，网络故障不主动注销。
- 列表、条件查询和个人对账流水强制使用登录用户。详情、路由、轮询按归属校验，跨用户读返回 4001。订单列表允许不指定券，正常跨表查本人订单。精确路由缺失分片字段时在执行 SQL 前拒绝。订单写入消息也检查必要键。
- 轮询键为 `spotwave:seckill:order:status:<userId>:<orderId>`。旧键自然过期，不直接返回无法确认归属的旧状态。已落库订单可通过路由查回；升级前尚未落库且只有旧缓存的失败结果可能只能显示处理中。重复落库消息不再将终态覆盖为成功。超时、取消、退款状态可从数据库重建。

## P1 消费与调度

### Canal 消费和重放

`CanalBinlogConsumer` 使用独立的容器错误处理器，不改变其他消费者。关闭同步时不启动监听。单分区 0、单消费者线程按分区顺序处理，完成缓存操作、同步发送失效广播并确认已启用的网关驱逐成功后手动 ACK。失败间隔 1 秒重试两次，耗尽后由 Spring Kafka 将原记录和异常头写入同主题加 `.dlq` 的分区 0。等待 Kafka 发送结果，投递失败抛出异常并重新定位源记录，成功隔离后才提交源位点。交付语义为至少一次，隔离后允许后续记录继续。

重放按主键查数据库当前状态，避免旧 DELETE 删除后来重建的数据。跨节点通知只清本机 L1，去重键按节点区分。普通预热以 SET NX 初始化库存和资格额度，保留显式改库存的写入路径。Canal 仅匹配店铺、秒杀券和普通券分表，排除订单及流水表。

先查看错误日志中的源 topic、partition、offset，并核对死信头、行主键和当前业务状态。修复依赖后按 **死信自身的 offset** 逐条重放，示例选取 0。以下命令适用于仓库根目录的 PowerShell 7。

```powershell
docker exec spotwave-kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server kafka:29092 --topic spotwave-canal-binlog.dlq --partition 0 --offset 0 --max-messages 1 --timeout-ms 10000 --property print.headers=true --property print.offset=true
(Get-Content -Raw docker/canal/replay.sh).Replace("`r","") | docker exec -i spotwave-kafka bash -s -- 0
docker exec spotwave-kafka /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server kafka:29092 --describe --group spotwave-canal-binlog-sync-group
```

脚本只处理人工复核过的单行 FlatMessage，校验返回位点后同步发回原主题。损坏的载荷需要单独修复。重放不清理死信，不重置消费组。检查消费 lag、对应 Redis 键、各节点响应和网关响应后记录处理结果。单机 Kafka 不能提供跨机器容灾，死信仍受保留周期限制。

### 任务可靠性

未发现项目注册的 Quartz Job 或 Trigger。排除 Spring Boot 自动创建的空 Quartz 调度器，保留业务实际使用的 Spring Scheduling 和 Redisson 延迟队列。

| 任务 | 恢复与并发策略 |
| --- | --- |
| 15 分钟未支付关单 | 保留延迟消费。新增 OrderTimeoutRecovery，启动立即扫描，默认每轮结束 60 秒后重扫。固定截止时间，按 ID 游标每批 100 条跨分片读取。逐单调用事务服务，携带两处分片键，用 UNPAID 条件更新争抢关单权。异常单下轮重试。 |
| 对账与库存恢复 | 现有全局锁保护周期对账。剔除缺订单号或用户号的异常轨迹并计入人工处理。补查取消、超时和退款缺少的恢复记录，Lua 在轨迹保留期内按订单检查 :cancel，防止重复加库存。 |
| 热券预热 | 启动和每五分钟刷新各节点本地缓存，共享库存和额度按缺失初始化。 |
| 售前提醒 | 沿用 Redis 延迟队列、券与用户去重和每日频控。属尽力通知，未新增过期补发或外部送达保证。 |

开关沿用 `spotwave.order-timeout.enabled`，间隔由 `spotwave.order-timeout.recovery-delay-ms` 调整。有分布式锁时串行扫描，最终关单以数据库 CAS 为准。大表部署前需评估全分片扫描计划与索引。数据库与 Redis 仍依靠对账收敛，无法保证跨系统原子提交。

## P2 部署与监控

- 保留 Skydive 补充的三个配置值 `canal.instance.global.mode=spring`、`canal.instance.global.lazy=false`、`canal.instance.global.spring.xml=classpath:spring/file-instance.xml`。补充 Kafka 连接和确认参数，命名卷保存 Canal 实例位点。
- 现场 MySQL 报挂载配置可被所有用户写入而忽略，实际 GTID OFF。Compose 显式指定 server-id、ROW、FULL、GTID 和一致性检查，隔离库验证 GTID ON、ROW。已有实例升级前先备份原数据库及 Canal 的 `/home/admin/canal-server/conf/spotwave/meta.dat`，核对旧 binlog 仍可读，迁移位点到新卷并确认消费连续。不要对已有环境执行带删卷选项的 down。注意存量 Kafka 未配置专用持久卷，避免直接重建。
- 仅使用 Vite 直连时默认关闭 L0 主动驱逐。部署网关后为后端设置 `SPOTWAVE_EDGE_EVICT=true`，确认 `spotwave.canal-sync.openresty-evict-url` 可从后端访问。启用后网关异常将进入重试和死信。未启用时 L0 按 60 秒 TTL 刷新。
- Canal 探针检查 11112 上的实例订阅及 MySQL、Kafka 端口；OpenResty 的 `/healthz` 检查 Lua 共享字典，反代后端另查 `/actuator/health`。仓库根目录可运行 `docker compose config --quiet`、`docker compose ps` 和 `./docker/healthcheck.ps1`。Prometheus 新增 Canal 与 OpenResty 抓取目标及实例不可用、积压、死信增加、网关不可用四条告警，查看 [本地告警](http://localhost:9090/alerts)。未配置外部 Alertmanager 通知收件人。

## 复验结果

| 验证 | 结果 |
| --- | --- |
| Maven | JDK 22，编译目标 17，22 模块，46 项测试通过，失败、错误、跳过均为 0。沙箱中 Mockito 自附加停滞，改由 Surefire 显式加载本地 mockito-core 5.17.0 javaagent 后通过。新增缓存、登录上下文、用户隔离、空键、重试和补偿回归。 |
| 前端 | Vite 生产构建通过，存在大分包提示。Vite SSR 加载真实 Pinia 和 Axios 模块，校验有效 token、HTTP 401 清理及迟到的业务 401 不影响新用户。 |
| 接口与秒杀 | 店铺 1、5 的详情、券列表、购买榜通过，5 的券列表为空。店铺 1 的券 2001 获取资格令牌并完成隔离下单。两组短期 Redis 模拟会话分别落到不同用户分库。缺失、过期和缺 ID 返回 401，伪造 userId 无法读到对方订单。 |
| 关单 | 停止隔离后端，将第一张测试订单创建时间调早 30 分钟，重启后状态变为 4。第二张在两个 JVM 运行时同样回拨，两个实例均使用 10 秒测试扫描周期。两次数据库与 Redis 库存均从 99 恢复到 100，未重复回补。 |
| CDC 与故障 | 测试库更新店名后，Canal 记录 2 行 ACK，Kafka 位点到 2，Redis 与网关更新。停网关注入故障，观察到两次重试、1 条死信、计数器 1。恢复后重放，重启 Canal 从 binlog.000002 位点 4061 恢复。重放旧事件后保留新店名，消费组 lag 0。双 JVM 和网关均读到后续新值。 |
| 干净启动 | 重新创建空卷，MySQL、Redis、Kafka、Canal、OpenResty、Prometheus 六项通过 Compose 健康门控。两个新增抓取目标均为 UP，promtool 配置和 4 条规则、OpenResty 配置语法均通过。 |

干净编译复现 7 条 Maven WARNING。HybridSearchDto、OrderQueryDto 的分页默认值及两个订阅 DTO 的渠道共 6 处使用 `@Builder.Default` 修复。剩下 1 条来自 ShardingSphere 经 ElasticJob、Curator、ZooKeeper 间接引入的 `org.apache.yetus:audience-annotations:0.5.0`，其旧 POM 两处引用 JDK 22 不存在的 tools.jar。未强制替换传递依赖。运行时 Redisson 仍会报告 RDelayedQueue 弃用，本次保留既有队列并以订单扫描补偿。

第一阶段未覆盖完整浏览器点击、真实验证码登录、支付渠道、AI 与搜索全链路、生产存量位点迁移、Kafka 与死信同时不可写、长时间断电及压测。双 JVM 测试验证了结果，未强制两条线程在同一时刻命中 CAS。告警已验证加载和指标，未演练外部通知。
