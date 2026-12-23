-- 确认预读的目标集合仍完整，避免漏掉并发新增的订阅。
if redis.call('SCARD', KEYS[2]) ~= #KEYS - 3 then return -1 end
for i = 4, #KEYS do
  if redis.call('SISMEMBER', KEYS[2], KEYS[i]) == 0 then return -1 end
end
for i = 4, #KEYS do
  local target = KEYS[i]
  redis.call('ZREM', target, ARGV[1])
end
redis.call('DEL', KEYS[1], KEYS[2], KEYS[3])
return 1
