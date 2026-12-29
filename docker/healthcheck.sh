#!/usr/bin/env bash
set -euo pipefail

APP_URL="${1:-http://127.0.0.1:8081}"
echo "=== SpotWave Stack Healthcheck ==="

check_http() {
  local name="$1"
  local url="$2"
  if curl -fsS --max-time 5 "$url" >/dev/null 2>&1; then
    printf "[PASS] %-22s -> %s\n" "$name" "$url"
  else
    printf "[WARN] %-22s -> unreachable (%s)\n" "$name" "$url"
  fi
}

check_tcp() {
  local name="$1"
  local port="$2"
  if (echo >/dev/tcp/127.0.0.1/"$port") >/dev/null 2>&1; then
    printf "[PASS] %-22s -> TCP 127.0.0.1:%s OPEN\n" "$name" "$port"
  else
    printf "[WARN] %-22s -> TCP 127.0.0.1:%s CLOSED\n" "$name" "$port"
  fi
}

check_tcp "MySQL 8 (wave_0/1)" 13306
check_tcp "Redis 7" 6379
check_tcp "Kafka (KRaft)" 9092
check_http "Prometheus" "http://127.0.0.1:9090/-/healthy"
check_http "Grafana" "http://127.0.0.1:3000/api/health"
check_http "OpenResty Lua" "http://127.0.0.1:8080/healthz"
check_http "OpenResty upstream" "http://127.0.0.1:8080/actuator/health"
if docker compose exec -T canal-server curl -fsS --max-time 5 http://127.0.0.1:11112/metrics | grep -E '^canal_instance_subscriptions.*spotwave.* [1-9]' >/dev/null; then
  echo "[PASS] Canal subscription"
else
  echo "[WARN] Canal subscription unavailable"
fi
check_http "SpotWave Health" "$APP_URL/actuator/health"
check_http "SpotWave Prometheus" "$APP_URL/actuator/prometheus"
