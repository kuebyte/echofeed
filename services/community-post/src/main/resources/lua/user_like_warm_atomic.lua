-- 原子预热用户完整点赞集合（自动写入 "0" 哨兵并刷新滑动 TTL，分批 SADD 防止参数栈溢出）
-- KEYS[1]: community:user:like:{uid}
-- ARGV[1]: TTL 秒数
-- ARGV[2..N]: 待写入成员（首元素固定为哨兵 "0"）
local ttl = tonumber(ARGV[1])
local total = #ARGV
for i = 2, total, 500 do
    local upper = math.min(i + 499, total)
    redis.call('SADD', KEYS[1], unpack(ARGV, i, upper))
end
if ttl and ttl > 0 then
    redis.call('EXPIRE', KEYS[1], ttl)
end
return 1
