-- SpotWave sliding window rate limiter (ZSet based)
-- KEYS[1]: rate limit ZSet key
-- ARGV[1]: window size in milliseconds
-- ARGV[2]: max allowed requests in window
-- ARGV[3]: current timestamp in milliseconds (optional, uses Redis TIME if <= 0)
-- ARGV[4]: unique member id for this request
-- Returns: {allowed(1/0), currentCount, remaining, retryAfterMs}

local key = KEYS[1]
local windowMs = tonumber(ARGV[1])
local limit = tonumber(ARGV[2])
local nowMs = tonumber(ARGV[3])
local member = ARGV[4]

if not nowMs or nowMs <= 0 then
    local t = redis.call('TIME')
    nowMs = tonumber(t[1]) * 1000 + math.floor(tonumber(t[2]) / 1000)
end

local windowStart = nowMs - windowMs
redis.call('ZREMRANGEBYSCORE', key, 0, windowStart)

local current = redis.call('ZCARD', key)
if current >= limit then
    local oldest = redis.call('ZRANGE', key, 0, 0, 'WITHSCORES')
    local retryAfterMs = windowMs
    if oldest and #oldest >= 2 then
        local oldestTs = tonumber(oldest[2])
        retryAfterMs = math.max(1, (oldestTs + windowMs) - nowMs)
    end
    return {0, current, 0, retryAfterMs}
end

redis.call('ZADD', key, nowMs, member)
redis.call('PEXPIRE', key, windowMs + 1000)

local updated = current + 1
local remaining = math.max(0, limit - updated)
return {1, updated, remaining, 0}
