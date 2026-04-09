-- 评论动作固定窗口原子限流脚本（适配 Redisson StringCodec.INSTANCE）
-- KEYS[1]: community:comment:limit:{scene}:{actorId}:{action}
-- ARGV[1]: 单窗口最大允许次数
-- ARGV[2]: 窗口毫秒数（默认 60000）
-- 返回值: {allowed(1/0), currentCount, retryAfterMs}
local current = redis.call('INCR', KEYS[1])
if current == 1 then
    redis.call('PEXPIRE', KEYS[1], tonumber(ARGV[2]))
end
local limit = tonumber(ARGV[1])
if current <= limit then
    return {1, current, 0}
end
local pttl = redis.call('PTTL', KEYS[1])
if pttl < 0 then
    redis.call('PEXPIRE', KEYS[1], tonumber(ARGV[2]))
    pttl = tonumber(ARGV[2])
end
return {0, current, pttl}
