-- SpotWave atomic seckill stock deduction, one-per-user guard, and trace log writer
-- KEYS[1]: stock key            (spotwave:seckill:stock:{voucherId})
-- KEYS[2]: purchased users set  (spotwave:seckill:order:users:{voucherId})
-- KEYS[3]: trace log hash       (spotwave:seckill:trace:log:{voucherId})
-- ARGV[1]: voucherId
-- ARGV[2]: userId
-- ARGV[3]: orderId
-- ARGV[4]: traceId
-- ARGV[5]: voucherStatus (1 = ON_SHELF)
-- ARGV[6]: beginEpochSec
-- ARGV[7]: endEpochSec
-- ARGV[8]: traceTtlSec (default 1209600 = 14 days)
-- Returns: {code, beforeQty, afterQty, redisNowSec}
-- Codes: 0=OK, 1=OFF_SHELF, 2=NOT_STARTED, 3=ENDED, 4=STOCK_UNINITIALIZED, 5=OUT_OF_STOCK, 6=REPEAT_ORDER

local stockKey = KEYS[1]
local userSetKey = KEYS[2]
local traceHashKey = KEYS[3]

local voucherId = ARGV[1]
local userId = ARGV[2]
local orderId = ARGV[3]
local traceId = ARGV[4]
local status = tonumber(ARGV[5]) or 1
local beginSec = tonumber(ARGV[6]) or 0
local endSec = tonumber(ARGV[7]) or 0
local traceTtl = tonumber(ARGV[8]) or 1209600

local t = redis.call('TIME')
local nowSec = tonumber(t[1])

if status ~= 1 then
    return {1, 0, 0, nowSec}
end

if beginSec > 0 and nowSec < beginSec then
    return {2, 0, 0, nowSec}
end

if endSec > 0 and nowSec > endSec then
    return {3, 0, 0, nowSec}
end

local stockRaw = redis.call('GET', stockKey)
if not stockRaw then
    return {4, 0, 0, nowSec}
end

local beforeQty = tonumber(stockRaw)
if not beforeQty or beforeQty <= 0 then
    return {5, beforeQty or 0, beforeQty or 0, nowSec}
end

if redis.call('SISMEMBER', userSetKey, userId) == 1 then
    return {6, beforeQty, beforeQty, nowSec}
end

local afterQty = redis.call('INCRBY', stockKey, -1)
redis.call('SADD', userSetKey, userId)
local userSetTtl = traceTtl
if endSec > nowSec then
    local windowPlusBuffer = (endSec - nowSec) + 86400
    if windowPlusBuffer > userSetTtl then
        userSetTtl = windowPlusBuffer
    end
end
redis.call('EXPIRE', userSetKey, userSetTtl)

local traceJson = cjson.encode({
    orderId = tostring(orderId),
    userId = tostring(userId),
    voucherId = tostring(voucherId),
    traceId = tostring(traceId),
    beforeQty = beforeQty,
    changeQty = -1,
    afterQty = afterQty,
    logType = 1,
    ts = nowSec
})
redis.call('HSET', traceHashKey, orderId, traceJson)
redis.call('EXPIRE', traceHashKey, traceTtl)

return {0, beforeQty, afterQty, nowSec}
