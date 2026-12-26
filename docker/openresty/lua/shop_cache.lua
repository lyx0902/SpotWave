-- SpotWave OpenResty L0 Shared Dictionary Shop Cache (U4)
local cache = ngx.shared.spotwave_shop_cache
local shop_id = ngx.var[1]
local cache_key = "spotwave:edge:shop:" .. shop_id

local cached = cache:get(cache_key)
if cached then
    ngx.header["X-SpotWave-Cache"] = "HIT-OPENRESTY"
    ngx.header["Content-Type"] = "application/json; charset=utf-8"
    ngx.say(cached)
    return
end

local res = ngx.location.capture("/internal/shop/" .. shop_id)
if not res then
    ngx.status = 502
    ngx.say('{"code":502,"success":false,"message":"SpotWave upstream unavailable"}')
    return
end

ngx.status = res.status
ngx.header["X-SpotWave-Cache"] = "MISS-OPENRESTY"
ngx.header["Content-Type"] = "application/json; charset=utf-8"

if res.status == 200 and res.body and #res.body > 0 then
    cache:set(cache_key, res.body, 60)
elseif res.status == 404 then
    cache:set(cache_key, res.body, 15)
end

ngx.say(res.body)
