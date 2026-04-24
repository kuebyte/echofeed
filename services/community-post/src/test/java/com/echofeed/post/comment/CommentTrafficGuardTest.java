package com.echofeed.post.comment;

import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.redis.LuaScriptExecutor;
import com.echofeed.post.comment.constant.CommentConstants;
import com.echofeed.post.comment.enums.CommentOperationType;
import com.echofeed.post.comment.manager.CommentTrafficManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.redisson.api.RScript;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 评论流量防线（外置 Lua 固定窗口限流与精选文章级机会锁）单元测试。
 */
class CommentTrafficGuardTest {

    private LuaScriptExecutor luaScriptExecutor;
    private CommentTrafficManager trafficManager;

    @BeforeEach
    void setUp() {
        luaScriptExecutor = mock(LuaScriptExecutor.class);
        trafficManager = new CommentTrafficManager(luaScriptExecutor);
    }

    @Test
    void shouldAllowAndDenyRateLimitUsingExternalLuaScriptAndFrozenKeyPrefix() {
        // 1. 窗口内放行
        when(luaScriptExecutor.evalSha(
                eq(CommentTrafficManager.SCRIPT_RATE_LIMIT),
                eq(RScript.Mode.READ_WRITE),
                eq(RScript.ReturnType.MULTI),
                eq(List.of("community:comment:limit:discover:1001:create")),
                eq("10"),
                eq("60000")
        )).thenReturn(List.of(1L, 1L, 0L));

        trafficManager.checkRateLimit(CommentConstants.SCENE_DISCOVER, 1001L, CommentOperationType.CREATE, 10);

        // 2. 超限返回 429 rate_limited 及精确 retryAfterMs
        when(luaScriptExecutor.evalSha(
                eq(CommentTrafficManager.SCRIPT_RATE_LIMIT),
                eq(RScript.Mode.READ_WRITE),
                eq(RScript.ReturnType.MULTI),
                eq(List.of("community:comment:limit:featured:1001:like")),
                eq("120"),
                eq("60000")
        )).thenReturn(List.of(0L, 121L, 4321L));

        BusinessException limited = assertThrows(BusinessException.class, () ->
                trafficManager.checkRateLimit(CommentConstants.SCENE_FEATURED, 1001L, CommentOperationType.LIKE, 120));
        assertEquals(429, limited.getCode());
        assertEquals(CommentConstants.REASON_RATE_LIMITED, limited.getReason());
        assertEquals(4321L, limited.getRetryAfterMs());

        // 3. Redis 故障时 fail-closed 返回 rate_limit_unavailable
        when(luaScriptExecutor.evalSha(
                anyString(), any(RScript.Mode.class), any(RScript.ReturnType.class), anyList(), any(), any()))
                .thenThrow(new RuntimeException("redis timeout"));
        BusinessException unavailable = assertThrows(BusinessException.class, () ->
                trafficManager.checkRateLimit(CommentConstants.SCENE_DISCOVER, 1001L, CommentOperationType.CREATE, 10));
        assertEquals(CommentConstants.REASON_RATE_LIMIT_UNAVAILABLE, unavailable.getReason());
    }

    @Test
    void shouldAcquireReleaseContendAndFailFastOnInterruptForOpportunityLock() {
        // 1. 抢锁成功且 close() 安全释放一次（重复 close 幂等不二次调用）
        when(luaScriptExecutor.evalSha(
                eq(CommentTrafficManager.SCRIPT_OPPORTUNITY_LOCK_ACQUIRE),
                eq(RScript.Mode.READ_WRITE),
                eq(RScript.ReturnType.INTEGER),
                eq(List.of("community:comment:opportunity:lock:500:1001")),
                anyString(),
                eq("5000")
        )).thenReturn(1L);

        CommentTrafficManager.OpportunityLockHandle handle = trafficManager.acquireOpportunityLock(500L, 1001L, 5000L);
        assertTrue(handle.isHeld());
        handle.close();
        handle.close();
        assertFalse(handle.isHeld());
        verify(luaScriptExecutor, times(1)).evalSha(
                eq(CommentTrafficManager.SCRIPT_OPPORTUNITY_LOCK_RELEASE),
                eq(RScript.Mode.READ_WRITE),
                eq(RScript.ReturnType.INTEGER),
                eq(List.of("community:comment:opportunity:lock:500:1001")),
                anyString()
        );

        // 2. 并发争用返回 busy_retry_later (429)
        when(luaScriptExecutor.evalSha(
                eq(CommentTrafficManager.SCRIPT_OPPORTUNITY_LOCK_ACQUIRE),
                eq(RScript.Mode.READ_WRITE),
                eq(RScript.ReturnType.INTEGER),
                eq(List.of("community:comment:opportunity:lock:500:1002")),
                anyString(),
                eq("5000")
        )).thenReturn(0L);
        BusinessException busy = assertThrows(BusinessException.class, () ->
                trafficManager.acquireOpportunityLock(500L, 1002L, 5000L));
        assertEquals(CommentConstants.REASON_BUSY_RETRY_LATER, busy.getReason());

        // 3. 非中断类 Redis 临时故障降级为 NOOP（依赖数据库唯一约束兜底）
        when(luaScriptExecutor.evalSha(
                eq(CommentTrafficManager.SCRIPT_OPPORTUNITY_LOCK_ACQUIRE),
                eq(RScript.Mode.READ_WRITE),
                eq(RScript.ReturnType.INTEGER),
                eq(List.of("community:comment:opportunity:lock:500:1003")),
                anyString(),
                eq("5000")
        )).thenThrow(new RuntimeException("connection reset"));
        CommentTrafficManager.OpportunityLockHandle degraded = trafficManager.acquireOpportunityLock(500L, 1003L, 5000L);
        assertFalse(degraded.isHeld());

        // 4. 线程中断时必须恢复中断标记并立即 fail-fast 返回 busy_retry_later（杜绝静默 NOOP）
        when(luaScriptExecutor.evalSha(
                eq(CommentTrafficManager.SCRIPT_OPPORTUNITY_LOCK_ACQUIRE),
                eq(RScript.Mode.READ_WRITE),
                eq(RScript.ReturnType.INTEGER),
                eq(List.of("community:comment:opportunity:lock:500:1004")),
                anyString(),
                eq("5000")
        )).thenThrow(new RuntimeException(new InterruptedException("interrupted")));
        try {
            BusinessException interruptedEx = assertThrows(BusinessException.class, () ->
                    trafficManager.acquireOpportunityLock(500L, 1004L, 5000L));
            assertEquals(CommentConstants.REASON_BUSY_RETRY_LATER, interruptedEx.getReason());
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }
}
