local mappedAt = redis.call('HGET', KEYS[1], 'projectedAtMillis')
if mappedAt and tonumber(mappedAt) > tonumber(ARGV[3]) then return 0 end
local connectionId = redis.call('HGET', KEYS[1], 'connectionId')
if (connectionId or '') ~= ARGV[1] then return -1 end
redis.call('HSET', KEYS[1], 'connectionId', '', 'projectedAtMillis', ARGV[3])
redis.call('SADD', KEYS[3], ARGV[2])
if not connectionId or connectionId == '' then return 0 end
redis.call('DEL', KEYS[4])
redis.call('SREM', KEYS[2], connectionId)
return 1
