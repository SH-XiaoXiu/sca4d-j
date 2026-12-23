if redis.call('HGET', KEYS[1], 'protocol') ~= ARGV[1] then return 0 end
local deviceId = redis.call('HGET', KEYS[1], 'deviceId')
if not deviceId then return 0 end
if deviceId ~= ARGV[2] then return -1 end
redis.call('DEL', KEYS[1])
redis.call('ZREM', KEYS[3], ARGV[3])
redis.call('ZREM', KEYS[2], ARGV[3])
return tonumber(deviceId)
