-- 原子切换 Feed 倒排临时索引并清除过期时间（RENAME + PERSIST），防止正式倒排索引继承临时 Key 的 TTL 而清空
-- KEYS[1]: 临时倒排键 community:feed:inverted:<scene>:tmp:<runId>
-- KEYS[2]: 正式倒排键 community:feed:inverted:<scene>
if redis.call('EXISTS', KEYS[1]) == 0 then
    return 0
end
redis.call('RENAME', KEYS[1], KEYS[2])
redis.call('PERSIST', KEYS[2])
return 1
