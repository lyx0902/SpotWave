-- SpotWave OpenResty L0 Cache Eviction Endpoint (POST + X-Internal-Token + safe JSON, U4)
local cjson = require("cjson.safe")
ngx.header["Content-Type"] = "application/json; charset=utf-8"

if ngx.req.get_method() ~= "POST" then
    ngx.status = 405
    ngx.say(cjson.encode({ code = 405, success = false, message = "Method Not Allowed: use POST" }))
    return ngx.exit(405)
end

local expected_token = os.getenv("SPOTWAVE_EDGE_EVICT_TOKEN")
if not expected_token or expected_token == "" then
    expected_token = "spotwave-internal-evict-2026"
end
local provided_token = ngx.req.get_headers()["X-Internal-Token"]
if provided_token ~= expected_token then
    ngx.status = 403
    ngx.say(cjson.encode({ code = 403, success = false, message = "Forbidden: invalid internal eviction token" }))
    return ngx.exit(403)
end

local cache = ngx.shared.spotwave_shop_cache
local args = ngx.req.get_uri_args()
local shop_id = args["shopId"]

if shop_id ~= nil then
    if type(shop_id) ~= "string" or not shop_id:match("^%d+$") then
        ngx.status = 400
        ngx.say(cjson.encode({ code = 400, success = false, message = "Invalid numeric shopId parameter" }))
        return ngx.exit(400)
    end
    cache:delete("spotwave:edge:shop:" .. shop_id)
    ngx.say(cjson.encode({ code = 200, success = true, message = "Evicted edge shop cache " .. shop_id }))
else
    cache:flush_all()
    ngx.say(cjson.encode({ code = 200, success = true, message = "Flushed all edge shop caches" }))
end
