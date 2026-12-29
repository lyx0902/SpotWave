-- SpotWave OpenResty L0 Shared Dictionary Shop Cache with single-flight resty.lock (U4)
local cache = ngx.shared.spotwave_shop_cache
local cjson = require("cjson.safe")
local resty_lock = require("resty.lock")

local shop_id = ngx.var[1]
local cache_key = "spotwave:edge:shop:" .. shop_id

local function pass_cors(res_headers)
    if res_headers then
        if res_headers["Access-Control-Allow-Origin"] then
            ngx.header["Access-Control-Allow-Origin"] = res_headers["Access-Control-Allow-Origin"]
        end
        if res_headers["Access-Control-Allow-Credentials"] then
            ngx.header["Access-Control-Allow-Credentials"] = res_headers["Access-Control-Allow-Credentials"]
        end
        if res_headers["Vary"] then
            ngx.header["Vary"] = res_headers["Vary"]
        end
    elseif ngx.var.http_origin then
        ngx.header["Access-Control-Allow-Origin"] = ngx.var.http_origin
        ngx.header["Access-Control-Allow-Credentials"] = "true"
        ngx.header["Vary"] = "Origin"
    end
end

local cached = cache:get(cache_key)
if cached then
    pass_cors(nil)
    ngx.header["X-SpotWave-Cache"] = "HIT-OPENRESTY"
    ngx.header["Content-Type"] = "application/json; charset=utf-8"
    ngx.say(cached)
    return
end

-- Single-flight lock prevents cold cache stampedes across workers
local lock, lock_err = resty_lock:new("spotwave_locks", { exptime = 5, timeout = 1.0 })
local locked = false
if lock then
    local elapsed, err = lock:lock("shop_load:" .. shop_id)
    if elapsed then
        locked = true
        local after_lock = cache:get(cache_key)
        if after_lock then
            lock:unlock()
            pass_cors(nil)
            ngx.header["X-SpotWave-Cache"] = "HIT-OPENRESTY"
            ngx.header["Content-Type"] = "application/json; charset=utf-8"
            ngx.say(after_lock)
            return
        end
    else
        ngx.log(ngx.WARN, "shop_cache lock acquire failed: ", err)
    end
else
    ngx.log(ngx.WARN, "shop_cache lock init failed: ", lock_err)
end

local res = ngx.location.capture("/internal/shop/" .. shop_id)
if locked then
    lock:unlock()
end

if not res or res.status >= 500 then
    pass_cors(res and res.header or nil)
    ngx.status = (res and res.status >= 500) and res.status or 502
    ngx.header["X-SpotWave-Cache"] = "BYPASS-ERROR"
    ngx.header["Content-Type"] = "application/json; charset=utf-8"
    ngx.say(cjson.encode({
        code = ngx.status,
        success = false,
        message = "SpotWave upstream unavailable"
    }))
    return
end

pass_cors(res.header)
ngx.status = res.status
ngx.header["X-SpotWave-Cache"] = "MISS-OPENRESTY"
ngx.header["Content-Type"] = "application/json; charset=utf-8"

if res.status == 200 and res.body and #res.body > 0 then
    local payload = cjson.decode(res.body)
    if type(payload) == "table" and payload.success == true then
        cache:set(cache_key, res.body, 60)
    end
end

ngx.say(res.body)
