-- 仅在用户点赞集合已预热（EXISTS=1）时原子移除 postId 并刷新滑动 TTL
-- KEYS[1]: community:user:like:{uid}
-- ARGV[1]: postId 字符串
-- ARGV[2]: TTL 秒数
if redis.call('EXISTS', KEYS[1]) == 1 then
    redis.call('SREM', KEYS[1], ARGV[1])
    redis.call('EXPIRE', KEYS[1], tonumber(ARGV[2]))
    return 1
end
return 0
