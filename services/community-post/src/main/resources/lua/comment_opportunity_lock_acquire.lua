-- 精选评论文章级并发机会锁原子加锁脚本（适配 Redisson StringCodec.INSTANCE）
-- KEYS[1]: community:comment:opportunity:lock:{postId}:{actorId}
-- ARGV[1]: 锁持有者唯一令牌
-- ARGV[2]: 租约毫秒数
-- 返回值: 1=抢锁成功，0=已被并发占用
if redis.call('SET', KEYS[1], ARGV[1], 'NX', 'PX', tonumber(ARGV[2])) then
    return 1
end
return 0
