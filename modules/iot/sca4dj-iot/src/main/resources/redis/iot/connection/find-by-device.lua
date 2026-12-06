-- KEYS 是一批 Device 的连接索引，返回值与 KEYS 顺序一一对应；每项是该 Device 的平铺连接字段列表。
-- 一次调用处理一批 Device，把 EVAL 分派开销摊到整批上，避免 Redis 单线程被逐设备脚本调用占满。
local connection_prefix = ARGV[1]
local now = tonumber(ARGV[2])

-- 与 TreeCode.childValue 一致，按 UTF-8 字节编码动态标识。
local function identifier(value)
    return 'V_' .. (string.gsub(value, '.', function(byte)
        return string.format('%02X', string.byte(byte))
    end))
end

local batch = {}
for position, index_key in ipairs(KEYS) do
    redis.call('ZREMRANGEBYSCORE', index_key, '-inf', now)
    local ids = redis.call('ZRANGEBYSCORE', index_key, now, '+inf')
    local result = {}
    for _, id in ipairs(ids) do
        local fields = redis.call(
            'HMGET',
            connection_prefix .. identifier(id),
            'deviceId',
            'protocol',
            'sessionId',
            'accessMethod',
            'connectedAtMillis'
        )
        if fields[1] then
            table.insert(result, id)
            for _, value in ipairs(fields) do
                table.insert(result, value or '')
            end
        else
            redis.call('ZREM', index_key, id)
        end
    end
    batch[position] = result
end

return batch
