package com.echofeed.post.comment.manager;

import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.redis.LuaScriptExecutor;
import com.echofeed.post.comment.constant.CommentConstants;
import com.echofeed.post.comment.enums.CommentErrorCode;
import com.echofeed.post.comment.enums.CommentOperationType;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RScript;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 评论流量防线管理器：
 * <ul>
 *     <li>通过 {@link LuaScriptExecutor} 执行外置固定窗口限流脚本（{@code lua/comment_rate_limit_fixed_window.lua}），
 *         固定键前缀 {@code community:comment:limit:{scene}:{actorId}:{action}}，严格使用外置脚本 SHA1 执行；</li>
 *     <li>通过外置原子加/解锁脚本管理精选频道文章级一次性机会锁（{@code community:comment:opportunity:lock:{postId}:{actorId}}），
 *         并在线程中断时立即恢复中断标志并快速失败返回 {@code busy_retry_later}（杜绝静默降级）。</li>
 * </ul>
 */
@Slf4j
@Component
public class CommentTrafficManager {

    public static final String SCRIPT_RATE_LIMIT = "lua/comment_rate_limit_fixed_window.lua";
    public static final String SCRIPT_OPPORTUNITY_LOCK_ACQUIRE = "lua/comment_opportunity_lock_acquire.lua";
    public static final String SCRIPT_OPPORTUNITY_LOCK_RELEASE = "lua/comment_opportunity_lock_release.lua";

    private static final long RATE_LIMIT_WINDOW_MS = 60_000L;
    private static final long DEFAULT_LOCK_TTL_MS = 5_000L;

    private final LuaScriptExecutor luaScriptExecutor;

    @Autowired
    public CommentTrafficManager(ObjectProvider<LuaScriptExecutor> luaScriptExecutorProvider) {
        this(luaScriptExecutorProvider != null ? luaScriptExecutorProvider.getIfAvailable() : null);
    }

    /**
     * 供单元测试直接构造。
     */
    public CommentTrafficManager(LuaScriptExecutor luaScriptExecutor) {
        this.luaScriptExecutor = luaScriptExecutor;
    }

    /**
     * 执行评论动作单用户分钟级固定窗口限流，超限时抛出带退避毫秒数的 {@code rate_limited}（429），
     * Redis 不可用时 fail-closed 抛出 {@code rate_limit_unavailable}（500）。
     */
    public void checkRateLimit(String scene, long actorId, CommentOperationType operation, int maxPerMinute) {
        if (luaScriptExecutor == null
                || scene == null || scene.isBlank()
                || actorId <= 0L
                || operation == null
                || operation.getRateLimitAction().isEmpty()
                || maxPerMinute <= 0) {
            throw CommentErrorCode.RATE_LIMIT_UNAVAILABLE.toException();
        }
        String key = CommentConstants.REDIS_KEY_RATE_LIMIT_PREFIX
                + scene + ":" + actorId + ":" + operation.getRateLimitAction();
        try {
            List<?> result = luaScriptExecutor.evalSha(
                    SCRIPT_RATE_LIMIT,
                    RScript.Mode.READ_WRITE,
                    RScript.ReturnType.MULTI,
                    List.of(key),
                    String.valueOf(maxPerMinute),
                    String.valueOf(RATE_LIMIT_WINDOW_MS)
            );
            if (result == null || result.size() < 3) {
                throw CommentErrorCode.RATE_LIMIT_UNAVAILABLE.toException();
            }
            long allowed = toLong(result.get(0));
            if (allowed == 0L) {
                long retryAfterMs = Math.max(1L, toLong(result.get(2)));
                throw CommentErrorCode.rateLimited(retryAfterMs);
            }
        } catch (BusinessException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            log.warn("评论限流脚本执行失败 key={}: {}", key, ex.getMessage());
            throw CommentErrorCode.RATE_LIMIT_UNAVAILABLE.toException(ex);
        }
    }

    /**
     * 获取精选频道文章级并发机会锁：
     * <ul>
     *     <li>当前线程已中断或加锁期间发生中断时，恢复中断标志并立即返回 {@code busy_retry_later}；</li>
     *     <li>锁已被并发请求占用时返回 {@code busy_retry_later}；</li>
     *     <li>非中断类 Redis 临时异常仅记告警并降级放行（数据库唯一约束作为最终强一致兜底）。</li>
     * </ul>
     */
    public OpportunityLockHandle acquireOpportunityLock(long postId, long actorId, long ttlMs) {
        if (Thread.currentThread().isInterrupted()) {
            throw CommentErrorCode.BUSY_RETRY_LATER.toException();
        }
        if (luaScriptExecutor == null || postId <= 0L || actorId <= 0L) {
            return OpportunityLockHandle.NOOP;
        }
        String lockKey = CommentConstants.REDIS_KEY_OPPORTUNITY_LOCK_PREFIX + postId + ":" + actorId;
        long effectiveTtlMs = ttlMs > 0L ? ttlMs : DEFAULT_LOCK_TTL_MS;
        String ownerToken = UUID.randomUUID().toString();
        Long acquired;
        try {
            acquired = luaScriptExecutor.evalSha(
                    SCRIPT_OPPORTUNITY_LOCK_ACQUIRE,
                    RScript.Mode.READ_WRITE,
                    RScript.ReturnType.INTEGER,
                    List.of(lockKey),
                    ownerToken,
                    String.valueOf(effectiveTtlMs)
            );
        } catch (RuntimeException ex) {
            if (isInterrupted(ex)) {
                Thread.currentThread().interrupt();
                throw CommentErrorCode.BUSY_RETRY_LATER.toException(ex);
            }
            log.warn("精选评论机会锁获取异常（已降级依赖数据库唯一约束兜底）key={}: {}", lockKey, ex.getMessage());
            return OpportunityLockHandle.NOOP;
        }
        if (acquired == null || acquired != 1L) {
            throw CommentErrorCode.BUSY_RETRY_LATER.toException();
        }
        return new OpportunityLockHandle(luaScriptExecutor, lockKey, ownerToken);
    }

    private static long toLong(Object raw) {
        if (raw instanceof Number n) {
            return n.longValue();
        }
        if (raw instanceof String s) {
            try {
                return Long.parseLong(s.trim());
            } catch (NumberFormatException ignored) {
                return 0L;
            }
        }
        return 0L;
    }

    private static boolean isInterrupted(Throwable ex) {
        Throwable cursor = ex;
        while (cursor != null) {
            if (cursor instanceof InterruptedException) {
                return true;
            }
            cursor = cursor.getCause();
        }
        return Thread.currentThread().isInterrupted();
    }

    /**
     * 机会锁自动释放句柄（仅在成功持锁且未重复释放时执行 Lua 安全解锁）。
     */
    public static final class OpportunityLockHandle implements AutoCloseable {

        public static final OpportunityLockHandle NOOP = new OpportunityLockHandle(null, null, null);

        private final LuaScriptExecutor luaScriptExecutor;
        private final String lockKey;
        private final String ownerToken;
        private final AtomicBoolean released = new AtomicBoolean(false);

        private OpportunityLockHandle(LuaScriptExecutor luaScriptExecutor, String lockKey, String ownerToken) {
            this.luaScriptExecutor = luaScriptExecutor;
            this.lockKey = lockKey;
            this.ownerToken = ownerToken;
        }

        public boolean isHeld() {
            return luaScriptExecutor != null && lockKey != null && !released.get();
        }

        @Override
        public void close() {
            if (luaScriptExecutor == null || lockKey == null || ownerToken == null) {
                return;
            }
            if (!released.compareAndSet(false, true)) {
                return;
            }
            try {
                luaScriptExecutor.evalSha(
                        SCRIPT_OPPORTUNITY_LOCK_RELEASE,
                        RScript.Mode.READ_WRITE,
                        RScript.ReturnType.INTEGER,
                        List.of(lockKey),
                        ownerToken
                );
            } catch (RuntimeException ex) {
                log.warn("精选评论机会锁释放失败 key={}: {}", lockKey, ex.getMessage());
            }
        }
    }
}
