local clientId = redis.call('HGET', KEYS[1], 'clientId')
-- 快照读取后到达的新投影必须保留。
if ARGV[3] then
  local projectedAt = redis.call('HGET', KEYS[1], 'projectedAtMillis')
  if projectedAt and tonumber(projectedAt) > tonumber(ARGV[3]) then return 0 end
end
if (clientId or '') ~= ARGV[1] then return -1 end
if clientId then
  local clientKey = KEYS[4]
  if redis.call('HGET', clientKey, 'connectionId') == ARGV[2] then
    redis.call('DEL', clientKey)
    redis.call('SREM', KEYS[3], clientId)
  end
end
redis.call('DEL', KEYS[1])
redis.call('SREM', KEYS[2], ARGV[2])
return clientId and 1 or 0
