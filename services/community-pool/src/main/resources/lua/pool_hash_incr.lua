-- 纯整数 HINCRBY 原子自增脚本（兼容 Redisson StringCodec，避免 HINCRBYFLOAT 产生浮点格式）
-- KEYS[1]: 目标 Hash 键（如 community:post:{post_id} 或 community:post:exposure:{user_id}）
-- ARGV[1]: Hash 字段名
-- ARGV[2]: 整数增量（可正可负）
-- ARGV[3]: 可选下限钳制标志，'1' 表示结果跌破 0 时原子钳制回 '0'（消除并发竞态与额外 RTT）
local val = redis.call('HINCRBY', KEYS[1], ARGV[1], tonumber(ARGV[2]))
if ARGV[3] == '1' and val < 0 then
    redis.call('HSET', KEYS[1], ARGV[1], '0')
    return 0
end
return val
