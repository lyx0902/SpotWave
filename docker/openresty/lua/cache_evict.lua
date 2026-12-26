-- SpotWave OpenResty L0 Cache Eviction Endpoint (invoked by Canal Binlog Sync)
local cache = ngx.shared.spotwave_shop_cache
local args = ngx.req.get_uri_args()
local shop_id = args["shopId"]

ngx.header["Content-Type"] = "application/json; charset=utf-8"
if shop_id then
    cache:delete("spotwave:edge:shop:" .. tostring(shop_id))
    ngx.say('{"code":200,"success":true,"message":"Evicted edge shop cache ' .. tostring(shop_id) .. '"}')
else
    cache:flush_all()
    ngx.say('{"code":200,"success":true,"message":"Flushed all edge shop caches"}')
end
