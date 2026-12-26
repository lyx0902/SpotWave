-- SpotWave token bucket rate limiter (Hash based)
-- KEYS[1]: token bucket hash key
-- ARGV[1]: bucket capacity (burst max tokens)
-- ARGV[2]: refill rate (tokens per second)
-- ARGV[3]: requested tokens (default 1)
-- ARGV[4]: current timestamp in milliseconds (optional, uses Redis TIME if <= 0)
-- ARGV[5]: key TTL in seconds
-- Returns: {allowed(1/0), remainingTokensInt, retryAfterMs}

local key = KEYS[1]
local capacity = tonumber(ARGV[1])
local refillRate = tonumber(ARGV[2])
local requested = tonumber(ARGV[3]) or 1
local nowMs = tonumber(ARGV[4])
local ttlSec = tonumber(ARGV[5]) or 120

if not nowMs or nowMs <= 0 then
    local t = redis.call('TIME')
    nowMs = tonumber(t[1]) * 1000 + math.floor(tonumber(t[2]) / 1000)
end

local data = redis.call('HMGET', key, 'tokens', 'last_refill_ms')
local tokens = tonumber(data[1])
local lastRefillMs = tonumber(data[2])

if not tokens or not lastRefillMs then
    tokens = capacity
    lastRefillMs = nowMs
else
    local elapsedSec = math.max(0, (nowMs - lastRefillMs) / 1000.0)
    tokens = math.min(capacity, tokens + elapsedSec * refillRate)
    lastRefillMs = nowMs
end

if tokens < requested then
    local deficit = requested - tokens
    local retryAfterMs = math.ceil((deficit / math.max(refillRate, 0.001)) * 1000)
    redis.call('HSET', key, 'tokens', tostring(tokens), 'last_refill_ms', tostring(lastRefillMs))
    redis.call('EXPIRE', key, ttlSec)
    return {0, math.floor(tokens), retryAfterMs}
end

tokens = tokens - requested
redis.call('HSET', key, 'tokens', tostring(tokens), 'last_refill_ms', tostring(lastRefillMs))
redis.call('EXPIRE', key, ttlSec)
return {1, math.floor(tokens), 0}
