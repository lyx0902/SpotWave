-- SpotWave seckill pre-authorization access token script
-- Supports two atomic modes:
--   MODE = "ISSUE":
--     KEYS[1]: token storage key (spotwave:seckill:access:token:{voucherId}:{userId})
--     KEYS[2]: voucher quota key (spotwave:seckill:access:quota:{voucherId})
--     ARGV[1]: "ISSUE"
--     ARGV[2]: generated token string
--     ARGV[3]: token TTL in seconds
--     Returns: {1, token} on success; {0, "ALREADY_ISSUED", existingToken} if active;
--              {-1, "QUOTA_EXHAUSTED"} if pre-auth quota depleted.
--
--   MODE = "VERIFY":
--     KEYS[1]: token storage key (spotwave:seckill:access:token:{voucherId}:{userId})
--     KEYS[2]: unused placeholder
--     ARGV[1]: "VERIFY"
--     ARGV[2]: client-submitted token
--     ARGV[3]: "1" to consume atomically, "0" to peek only
--     Returns: {1, "VALID"} or {0, "INVALID_OR_EXPIRED"}

local tokenKey = KEYS[1]
local quotaKey = KEYS[2]
local mode = ARGV[1]

if mode == 'ISSUE' then
    local existing = redis.call('GET', tokenKey)
    if existing then
        return {1, existing}
    end

    local quotaRaw = redis.call('GET', quotaKey)
    if quotaRaw then
        local quota = tonumber(quotaRaw)
        if not quota or quota <= 0 then
            return {-1, 'QUOTA_EXHAUSTED'}
        end
        redis.call('DECR', quotaKey)
    end

    local newToken = ARGV[2]
    local ttlSeconds = tonumber(ARGV[3]) or 180
    redis.call('SET', tokenKey, newToken, 'EX', ttlSeconds)
    return {1, newToken}
elseif mode == 'VERIFY' then
    local expected = redis.call('GET', tokenKey)
    local submitted = ARGV[2]
    local consume = ARGV[3]
    if not expected or expected ~= submitted then
        return {0, 'INVALID_OR_EXPIRED'}
    end
    if consume == '1' then
        redis.call('DEL', tokenKey)
    end
    return {1, 'VALID'}
end

return {-2, 'UNSUPPORTED_MODE'}
