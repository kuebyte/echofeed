-- 分钟级频控 ZSET 原子累加并首次设置过期时间脚本
-- KEYS[1] = 分钟级 ZSET 键（例如 collector:freq:uid:202612181530）
-- ARGV[1] = 成员标识（真实用户 ID 或设备 ID）
-- ARGV[2] = 正整数累加增量
-- ARGV[3] = 过期秒数 TTL
local count = tonumber(redis.call('ZINCRBY', KEYS[1], ARGV[2], ARGV[1]))
if redis.call('TTL', KEYS[1]) == -1 then
    redis.call('EXPIRE', KEYS[1], ARGV[3])
end
return count
