local group_code = ARGV[1]
local order_scope = ARGV[2]
local order_value = ARGV[3]
local merge_mode = ARGV[4]
local observed_at = ARGV[5]
local received_at = ARGV[6]
local covered_count = tonumber(ARGV[7])
local offset = 8
local covered = {}

for index = 1, covered_count do
    covered[ARGV[offset]] = true
    offset = offset + 1
end

local value_count = tonumber(ARGV[offset])
offset = offset + 1
local values = {}

for index = 1, value_count do
    values[ARGV[offset]] = ARGV[offset + 1]
    offset = offset + 2
end

local current_scope = redis.call('HGET', KEYS[1], 'orderScope')
if current_scope then
    if current_scope ~= order_scope then
        return 'CONFLICT_SCOPE'
    end

    local current_order = redis.call('HGET', KEYS[1], 'orderValue')
    local version = redis.call('HGET', KEYS[1], 'version')
    if order_value < current_order then
        return 'OLDER:' .. version
    end

    if order_value == current_order then
        for code, value in pairs(values) do
            if redis.call('HGET', KEYS[1], 'value:' .. code) ~= value then
                return 'CONFLICT_CONTENT'
            end
        end
        if merge_mode == 'SNAPSHOT' then
            for code, _ in pairs(covered) do
                if values[code] == nil and redis.call('HEXISTS', KEYS[1], 'value:' .. code) == 1 then
                    return 'CONFLICT_CONTENT'
                end
            end
        end
        return 'DUPLICATE:' .. version
    end
end

-- 写入前先记录值与旧值不同的属性：每条为 code、旧值 JSON、新值 JSON，用制表符分隔；
-- 旧值或新值为空串表示该侧没有值。JSON 编码会转义制表符和换行，不会与分隔符冲突。
local changes = {}
for code, value in pairs(values) do
    local old = redis.call('HGET', KEYS[1], 'value:' .. code)
    if old ~= value then
        changes[#changes + 1] = code .. '\t' .. (old or '') .. '\t' .. value
    end
end

if merge_mode == 'SNAPSHOT' then
    for code, _ in pairs(covered) do
        if values[code] == nil then
            local old = redis.call('HGET', KEYS[1], 'value:' .. code)
            if old then
                changes[#changes + 1] = code .. '\t' .. old .. '\t'
            end
            redis.call('HDEL', KEYS[1], 'value:' .. code)
        end
    end
end

for code, value in pairs(values) do
    redis.call('HSET', KEYS[1], 'value:' .. code, value)
end

local version = 1
local previous_version = 0
if current_scope then
    previous_version = tonumber(redis.call('HGET', KEYS[1], 'version'))
    version = previous_version + 1
end
redis.call('HSET', KEYS[1],
    'orderScope', order_scope,
    'orderValue', order_value,
    'version', version,
    'observedAtMillis', observed_at,
    'receivedAtMillis', received_at)
redis.call('SADD', KEYS[2], group_code)

-- 写入后的完整属性值：每条为 code 和值 JSON，用制表符分隔，放在单独一行 "=" 之后。
local all = redis.call('HGETALL', KEYS[1])
local current_values = {}
for index = 1, #all, 2 do
    if string.sub(all[index], 1, 6) == 'value:' then
        current_values[#current_values + 1] = string.sub(all[index], 7) .. '\t' .. all[index + 1]
    end
end
return 'ACCEPTED:' .. version .. ':' .. previous_version .. '\n' .. table.concat(changes, '\n')
    .. '\n=\n' .. table.concat(current_values, '\n')
