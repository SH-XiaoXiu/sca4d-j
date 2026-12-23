-- 前 count 个键是设备索引，后续连接键按 ARGV 中的连接标识顺序排列。
local now = tonumber(ARGV[1])
local count = tonumber(ARGV[2])
local connections = {}
for i = 3, #ARGV do
    connections[ARGV[i]] = KEYS[count + i - 2]
end

local batch = {}
for position = 1, count do
    local index_key = KEYS[position]
    redis.call('ZREMRANGEBYSCORE', index_key, '-inf', now)
    local ids = redis.call('ZRANGEBYSCORE', index_key, now, '+inf')
    local result = {}
    for _, id in ipairs(ids) do
        if not connections[id] then return {} end
        local fields = redis.call(
            'HMGET',
            connections[id],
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
