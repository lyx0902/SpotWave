param(
    [string]$AppUrl = "http://127.0.0.1:8081"
)

$ErrorActionPreference = "Continue"
Write-Host "=== SpotWave Stack Healthcheck ===" -ForegroundColor Cyan

function Check-Endpoint($Name, $Url) {
    try {
        $resp = Invoke-WebRequest -Uri $Url -UseBasicParsing -TimeoutSec 5
        Write-Host ("[PASS] {0,-22} -> HTTP {1}" -f $Name, $resp.StatusCode) -ForegroundColor Green
    } catch {
        Write-Host ("[WARN] {0,-22} -> Unreachable ({1})" -f $Name, $Url) -ForegroundColor Yellow
    }
}

function Check-TcpPort($Name, $Port) {
    $ok = Test-NetConnection -ComputerName 127.0.0.1 -Port $Port -WarningAction SilentlyContinue
    if ($ok.TcpTestSucceeded) {
        Write-Host ("[PASS] {0,-22} -> TCP 127.0.0.1:{1} OPEN" -f $Name, $Port) -ForegroundColor Green
    } else {
        Write-Host ("[WARN] {0,-22} -> TCP 127.0.0.1:{1} CLOSED" -f $Name, $Port) -ForegroundColor Yellow
    }
}

Check-TcpPort "MySQL 8 (wave_0/1)" 13306
Check-TcpPort "Redis 7" 6379
Check-TcpPort "Kafka (KRaft)" 9092
Check-Endpoint "Prometheus" "http://127.0.0.1:9090/-/healthy"
Check-Endpoint "Grafana" "http://127.0.0.1:3000/api/health"
Check-Endpoint "SpotWave Health" "$AppUrl/actuator/health"
Check-Endpoint "SpotWave Prometheus" "$AppUrl/actuator/prometheus"
