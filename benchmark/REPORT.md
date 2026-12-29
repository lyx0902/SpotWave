# SpotWave 高并发压测与性能调优报告模板

## 1. 测试环境与资源基线
| 项目 | 规格配置 |
| :--- | :--- |
| CPU / 内存 | 填写实测宿主机规格（如 8C 16G） |
| JVM 参数 | `-Xms2g -Xmx2g -XX:+UseG1GC -XX:MaxGCPauseMillis=100` |
| 存储中间件 | MySQL 8.0（`wave_0`/`wave_1`）、Redis 7.2、Kafka 3.8 KRaft |
| 压测工具 | k6 v0.54+ / Apache JMeter 5.6.3 |
| 压测用户集 | 5,000+ 用户（`python benchmark/scripts/generate_users.py --count 5000`） |

---

## 2. 一键复现步骤

```bash
# 1. 拉起全套中间件（MySQL 映射宿主机 13306，OpenResty 映射 8080）
docker compose up -d

# 2. 启动后端（压测 /test/shop-no-cache/1 需开启无缓存对照开关）
# SPOTWAVE_BENCHMARK_NO_CACHE_ENDPOINT_ENABLED=true mvn -pl wave-core-service spring-boot:run

# 3. 生成 5,000 名分片测试用户、SQL 与 Redis Token CSV
python benchmark/scripts/generate_users.py --count 5000
mysql -h127.0.0.1 -P13306 -uroot -proot < benchmark/data/seed_users_wave_0.sql
mysql -h127.0.0.1 -P13306 -uroot -proot < benchmark/data/seed_users_wave_1.sql
cat benchmark/data/seed_redis_tokens.resp | redis-cli -h 127.0.0.1 --pipe

# 4. 依次运行 4 个 k6 核心场景
k6 run -e MODE=nocache benchmark/k6/01_hot_shop_query.js
k6 run -e MODE=cached  benchmark/k6/01_hot_shop_query.js
# 压测 OpenResty L0 共享字典网关层：
k6 run -e MODE=cached -e BASE_URL=http://127.0.0.1:8080 benchmark/k6/01_hot_shop_query.js
k6 run -e VOUCHER_ID=2001 benchmark/k6/02_seckill_high_concurrency.js
k6 run benchmark/k6/03_cache_penetration_bloom.js
k6 run benchmark/k6/04_rate_limit_protection.js

# 5. 压测结束后实库自动核对 Redis + wave_0/wave_1 一致性（并携带 ADMIN Token 触发对账）
python benchmark/scripts/verify_consistency.py --live --voucher-id 2001 \
  --mysql-port 13306 --trigger-reconcile --token <ADMIN_SESSION_TOKEN>
```

---

## 3. 核心压测指标记录表

### 场景 1：热点商户详情查询（无缓存 vs L1 Caffeine + L2 Redis）
| 架构模式 | 并发 VU | QPS | 平均延迟 (ms) | P95 (ms) | P99 (ms) | MySQL CPU |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: |
| 无缓存直查 (`/test/shop-no-cache/1`) | 100 | _待实测回填_ | _待实测回填_ | _待实测回填_ | _待实测回填_ | _待实测回填_ |
| L1+L2 多级缓存 (`/shop/1`) | 100 | _待实测回填_ | _待实测回填_ | _待实测回填_ | _待实测回填_ | _待实测回填_ |
| L0 OpenResty 共享字典 + L1/L2 (U4) | 100 | _待实测回填_ | _待实测回填_ | _待实测回填_ | _待实测回填_ | _待实测回填_ |

### 场景 2：高并发优惠券秒杀（5,000 独立用户争抢）
| 指标 | 验收目标 | 实测结果 |
| :--- | :--- | :--- |
| 峰值 QPS | 持续稳定无 5xx | _待实测回填_ |
| P95 / P99 延迟 | `< 150ms / < 350ms` | _待实测回填_ |
| 超卖检测 (`redis_stock + db_orders == init_stock`) | **100% 守恒（0 超卖）** | _待校验脚本回填_ |
| 一人一单检测 (`distinct_users == db_orders`) | **0 重复下单** | _待校验脚本回填_ |
| 对账与回滚审计 (`tb_voucher_reconcile_log` / `tb_rollback_failure_log`) | **0 未修复异常** | _待校验脚本回填_ |

### 场景 3 & 4：缓存穿透攻击与多维限流降级
| 场景 | 核心指标 | 验收目标 | 实测结果 |
| :--- | :--- | :--- | :--- |
| 缓存穿透（随机非法 ShopID） | `spotwave_cache_access_total{layer="bloom_reject"}` | 拦截率 ≥ 99%，DB 回源接近 0 | _待实测回填_ |
| 突发限流与渐进惩罚 | `spotwave_rate_limit_decision_total{scene="test_probe",dimension="IP",allowed="false"}` | 超过阈值稳定拦截并触发黑名单保护 | _待实测回填_ |

---

## 4. 性能调优清单
1. **JVM 与 Tomcat**：开启虚拟线程或合理调整 `server.tomcat.threads.max`（200–400），G1GC 控停顿 `< 100ms`。
2. **Redis 与 Lettuce**：调大 Lettuce 连接池 `max-active=64`，关闭慢查询全量 `KEYS` 扫描，核心路径全用单次往返 Lua 脚本。
3. **Kafka 异步削峰**：订单主题按 `orderId` 哈希分区（推荐 6–12 分区），配合 `linger.ms=5`、`batch.size=32768` 提升批量吞吐。
4. **ShardingSphere 连接池**：`wave_0` / `wave_1` HikariCP `maximumPoolSize` 匹配 MySQL `max_connections`，高频查询严格携带分片键避免广播路由。
