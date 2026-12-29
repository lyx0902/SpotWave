-- SpotWave atomic seckill rollback & order-cancel stock restoration script
-- KEYS[1]: stock key            (spotwave:seckill:stock:{voucherId})
-- KEYS[2]: purchased users set  (spotwave:seckill:order:users:{voucherId})
-- KEYS[3]: trace log hash       (spotwave:seckill:trace:log:{voucherId})
-- ARGV[1]: voucherId
-- ARGV[2]: userId
-- ARGV[3]: orderId
-- ARGV[4]: traceId
-- ARGV[5]: operateType (2=ROLLBACK_STOCK_ONLY, 3=ROLLBACK_STOCK_AND_USER, 4=CANCEL_RESTORE)
-- ARGV[6]: traceTtlSec (default 1209600 = 14 days)
-- Returns: {1, beforeQty, afterQty, redisNowSec}

local stockKey = KEYS[1]
local userSetKey = KEYS[2]
local traceHashKey = KEYS[3]

local voucherId = ARGV[1]
local userId = ARGV[2]
local orderId = ARGV[3]
local traceId = ARGV[4]
local operateType = tonumber(ARGV[5]) or 3
local traceTtl = tonumber(ARGV[6]) or 1209600

local t = redis.call('TIME')
local nowSec = tonumber(t[1])

local stockRaw = redis.call('GET', stockKey)
local beforeQty = tonumber(stockRaw) or -1
local afterQty = beforeQty
local logType = 2
local hashField = orderId .. ':rollback'

if operateType == 4 then
    logType = 3
    hashField = orderId .. ':cancel'
    -- The order CAS and reconciliation may race. Restore once per order.
    if redis.call('HEXISTS', traceHashKey, hashField) == 1 then
        return {1, beforeQty, beforeQty, nowSec}
    end
    if stockRaw then
        afterQty = redis.call('INCRBY', stockKey, 1)
    end
    redis.call('SREM', userSetKey, userId)
elseif operateType == 3 then
    -- Idempotent rollback: restore stock atomically instead of DEL stockKey (prevents in-flight oversale storm)
    if redis.call('HEXISTS', traceHashKey, hashField) == 1 then
        return {1, beforeQty, beforeQty, nowSec}
    end
    if stockRaw then
        afterQty = redis.call('INCRBY', stockKey, 1)
    end
    redis.call('SREM', userSetKey, userId)
else
    -- ROLLBACK_STOCK_ONLY (operateType == 2): idempotent atomic stock restore without evicting user guard
    if redis.call('HEXISTS', traceHashKey, hashField) == 1 then
        return {1, beforeQty, beforeQty, nowSec}
    end
    if stockRaw then
        afterQty = redis.call('INCRBY', stockKey, 1)
    end
end

local traceJson = cjson.encode({
    orderId = tostring(orderId),
    userId = tostring(userId),
    voucherId = tostring(voucherId),
    traceId = tostring(traceId),
    beforeQty = beforeQty,
    changeQty = 1,
    afterQty = afterQty,
    logType = logType,
    operateType = operateType,
    ts = nowSec
})
redis.call('HSET', traceHashKey, hashField, traceJson)
redis.call('EXPIRE', traceHashKey, traceTtl)

return {1, beforeQty, afterQty, nowSec}
