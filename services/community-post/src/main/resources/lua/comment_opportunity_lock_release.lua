-- 精选评论文章级并发机会锁原子安全释放脚本（仅持有者可删除，防误删他人租约）
-- KEYS[1]: community:comment:opportunity:lock:{postId}:{actorId}
-- ARGV[1]: 锁持有者唯一令牌
-- 返回值: 1=释放成功，0=非持有者或已过期
if redis.call('GET', KEYS[1]) == ARGV[1] then
    return redis.call('DEL', KEYS[1])
end
return 0
