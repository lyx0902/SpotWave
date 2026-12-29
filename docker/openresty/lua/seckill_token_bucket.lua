-- SpotWave OpenResty Edge Token Bucket Guard for Seckill Ingress (multi-worker atomic via resty.lock, U4)
if ngx.req.get_method() == "OPTIONS" then
    return
end

local dict = ngx.shared.spotwave_rate_limit
local resty_lock = require("resty.lock")
local client_ip = ngx.var.remote_addr or "unknown"
local bucket_key = "spotwave:edge:tb:" .. client_ip

local capacity = 30.0
local refill_per_sec = 15.0
local now = ngx.now()

local tokens_key = bucket_key .. ":tokens"
local ts_key = bucket_key .. ":ts"

local lock = resty_lock:new("spotwave_locks", { exptime = 2, timeout = 0.2 })
local locked = false
if lock then
    local elapsed = lock:lock("tb:" .. client_ip)
    if elapsed then
        locked = true
    end
end

local tokens = dict:get(tokens_key)
local last_ts = dict:get(ts_key)

if not tokens or not last_ts then
    tokens = capacity
    last_ts = now
else
    local elapsed = math.max(0, now - last_ts)
    tokens = math.min(capacity, tokens + elapsed * refill_per_sec)
    last_ts = now
end

if tokens < 1.0 then
    dict:set(tokens_key, tokens, 120)
    dict:set(ts_key, last_ts, 120)
    if locked then
        lock:unlock()
    end
    ngx.status = 429
    ngx.header["Content-Type"] = "application/json; charset=utf-8"
    ngx.header["X-SpotWave-Edge-Limit"] = "REJECTED"
    ngx.say('{"code":429,"success":false,"message":"触发网关边缘令牌桶限流保护，请稍后重试"}')
    return ngx.exit(429)
end

tokens = tokens - 1.0
dict:set(tokens_key, tokens, 120)
dict:set(ts_key, last_ts, 120)
if locked then
    lock:unlock()
end
ngx.header["X-SpotWave-Edge-Limit"] = "ALLOWED"
