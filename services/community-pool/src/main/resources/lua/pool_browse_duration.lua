-- 单脚本原子累加当日场景浏览时长并更新最后写入时间戳，均绑定次日 CST 零点过期（消除 2N RTT）
-- KEYS[1]: community:browse_duration:{scene}:{user_id}:{yyyyMMdd}
-- KEYS[2]: 可选 community:browse_duration_ts:{scene}:{user_id}:{yyyyMMdd}
-- ARGV[1]: 累加秒数
-- ARGV[2]: 次日 Asia/Shanghai 00:00:00 的 Unix 秒时间戳（EXPIREAT）
-- ARGV[3]: 当前写入 Unix 秒时间戳（写入 KEYS[2]）
local val = redis.call('INCRBY', KEYS[1], tonumber(ARGV[1]))
if redis.call('TTL', KEYS[1]) == -1 then
    redis.call('EXPIREAT', KEYS[1], tonumber(ARGV[2]))
end
if KEYS[2] and KEYS[2] ~= '' then
    redis.call('SET', KEYS[2], ARGV[3])
    redis.call('EXPIREAT', KEYS[2], tonumber(ARGV[2]))
end
return val
