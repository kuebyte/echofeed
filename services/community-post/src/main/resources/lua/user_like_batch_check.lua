-- 原子检查用户点赞集合是否存在；若存在则通过 O(K) SMISMEMBER 批量探测并刷新滑动 TTL，避免 O(N) SMEMBERS 拉全量
-- KEYS[1]: community:user:like:{uid}
-- ARGV[1]: TTL 秒数
-- ARGV[2..N]: 待检测的 postId 字符串列表
if redis.call('EXISTS', KEYS[1]) == 0 then
    return nil
end
local ttl = tonumber(ARGV[1])
if ttl and ttl > 0 then
    redis.call('EXPIRE', KEYS[1], ttl)
end
if #ARGV < 2 then
    return {}
end
return redis.call('SMISMEMBER', KEYS[1], unpack(ARGV, 2, #ARGV))
