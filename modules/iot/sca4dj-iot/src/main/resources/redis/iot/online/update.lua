-- 原子更新全局在线设备索引：成员为 Device 标识，score 为在线结论的有效截止毫秒。
-- KEYS[1] Device 连接反向索引，KEYS[2] 在线设备索引。
-- ARGV[1] Device 标识，ARGV[2] 策略计算的截止毫秒（不晚于 now 表示不在线），
-- ARGV[3] 计算时观察到的连接证据最晚失效毫秒，ARGV[4] 模式 RAISE 或 SET，ARGV[5] 当前毫秒。
local now = tonumber(ARGV[5])
local valid_until = tonumber(ARGV[2])

-- 有界地顺带清理已过期成员，读路径不写 Redis。
local stale = redis.call('ZRANGEBYSCORE', KEYS[2], '-inf', now, 'LIMIT', 0, 20)
if #stale > 0 then redis.call('ZREM', KEYS[2], unpack(stale)) end

if ARGV[4] == 'SET' then
  -- 证据减少（断开、对账、重建）：若计算后又登记了更晚失效的连接，本次结果已过时，
  -- 由新连接自己的 RAISE 负责，这里不覆盖。
  redis.call('ZREMRANGEBYSCORE', KEYS[1], '-inf', now)
  local top = redis.call('ZREVRANGE', KEYS[1], 0, 0, 'WITHSCORES')
  if #top > 0 and tonumber(top[2]) > tonumber(ARGV[3]) then return 0 end
  if valid_until <= now then
    redis.call('ZREM', KEYS[2], ARGV[1])
    return 1
  end
  redis.call('ZADD', KEYS[2], valid_until, ARGV[1])
else
  -- 证据增加（登记、续期）：截止时间只升不降，并发写入互不覆盖。
  if valid_until <= now then return 0 end
  redis.call('ZADD', KEYS[2], 'GT', valid_until, ARGV[1])
end

-- 索引 key 的有效期不能短于任一成员的截止时间。
local remaining = valid_until - now
if redis.call('PTTL', KEYS[2]) < remaining then
  redis.call('PEXPIRE', KEYS[2], remaining)
end
return 1
