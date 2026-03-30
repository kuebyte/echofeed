-- 单键原子修补主发现流正排快照（按 updated_at 版本号保护并发计数字段不被回滚）
-- KEYS[1]: community:post:{post_id}
-- ARGV[1]: pgVersion (updated_at Unix 秒)
-- ARGV[2..n]: 三元组 (field, value, mode)，其中 mode='v' 表示版本陈旧时允许覆写，mode='c' 表示仅在缺失或空串时补齐
if redis.call('HEXISTS', KEYS[1], 'status') == 0 then
    return 0
end
local version = tonumber(redis.call('HGET', KEYS[1], 'updated_at') or '0') or 0
local pgVersion = tonumber(ARGV[1])
if version > pgVersion then
    return 0
end
local stale = version < pgVersion
local n = 0
for i = 2, #ARGV, 3 do
    local current = redis.call('HGET', KEYS[1], ARGV[i])
    local value = ARGV[i + 1]
    if not current or (current == '' and value ~= '') or (stale and ARGV[i + 2] == 'v' and current ~= value) then
        redis.call('HSET', KEYS[1], ARGV[i], value)
        n = n + 1
    end
end
return n
