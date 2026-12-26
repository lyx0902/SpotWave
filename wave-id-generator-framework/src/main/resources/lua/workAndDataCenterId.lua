-- SpotWave Snowflake workerId & datacenterId atomic slot allocator
-- KEYS[1]: hash key storing current allocated slot counters (e.g. spotwave:id_gen:snowflake_slot)
-- ARGV[1]: max workerId (default 31)
-- ARGV[2]: max datacenterId (default 31)
-- Returns: {datacenterId, workerId}

local key = KEYS[1]
local maxWorkerId = tonumber(ARGV[1]) or 31
local maxDatacenterId = tonumber(ARGV[2]) or 31
local workerSpan = maxWorkerId + 1
local totalSlots = workerSpan * (maxDatacenterId + 1)

local seq = redis.call('HINCRBY', key, 'slot_seq', 1)
local normalized = (seq - 1) % totalSlots
local datacenterId = math.floor(normalized / workerSpan)
local workerId = normalized % workerSpan

redis.call('HSET', key, 'last_datacenter_id', datacenterId, 'last_worker_id', workerId)
return {datacenterId, workerId}
