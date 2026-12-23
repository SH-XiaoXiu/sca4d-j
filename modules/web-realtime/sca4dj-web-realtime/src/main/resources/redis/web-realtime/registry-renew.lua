if redis.call('EXISTS', KEYS[1]) == 0 then
  return 0
end
-- 确认预读的目标集合仍完整，避免漏掉并发新增的订阅。
if redis.call('SCARD', KEYS[2]) ~= #KEYS - 3 then return -1 end
for i = 4, #KEYS do
  if redis.call('SISMEMBER', KEYS[2], KEYS[i]) == 0 then return -1 end
end
for i = 4, #KEYS do
  local target = KEYS[i]
  redis.call('ZADD', target, ARGV[2], ARGV[1])
  redis.call('PEXPIRE', target, ARGV[3] * 2)
end
redis.call('PEXPIRE', KEYS[1], ARGV[3])
redis.call('PEXPIRE', KEYS[2], ARGV[3])
redis.call('PEXPIRE', KEYS[3], ARGV[3])
return 1
