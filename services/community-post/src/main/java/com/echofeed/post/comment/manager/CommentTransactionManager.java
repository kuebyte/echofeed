package com.echofeed.post.comment.manager;

import io.github.kuebyte.base.core.exception.BusinessException;
import com.echofeed.post.comment.enums.CommentErrorCode;
import com.echofeed.post.comment.util.CommentSqlExceptionTranslator;
import com.echofeed.post.config.CommunityPostProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.function.Supplier;

/**
 * 评论子域数据库事务执行管理器：
 * <ul>
 *     <li>读快照统一采用 {@code REPEATABLE_READ + readOnly = true}，保障分页/定位/管理端列表一致性快照；</li>
 *     <li>写事务统一采用 {@code READ_COMMITTED} + 声明式事务超时，严禁在事务内夹杂外部审核 HTTP 或 Redis 限流调用；</li>
 *     <li>统一拦截 PG 锁超时（{@code 55P03}）、语句超时（{@code 57014}）与死锁（{@code 40P01}）转为 {@code busy_retry_later}，
 *         提交阶段异常统一收敛为 {@code result_unknown}。</li>
 * </ul>
 */
@Slf4j
@Component
public class CommentTransactionManager {

    private final TransactionTemplate readTemplate;
    private final TransactionTemplate writeTemplate;

    @Autowired
    public CommentTransactionManager(
            ObjectProvider<PlatformTransactionManager> txManagerProvider,
            CommunityPostProperties properties
    ) {
        this(txManagerProvider != null ? txManagerProvider.getIfAvailable() : null, properties);
    }

    public CommentTransactionManager(PlatformTransactionManager txManager, CommunityPostProperties properties) {
        CommunityPostProperties.CommentsConfig cfg = (properties != null && properties.getComments() != null)
                ? properties.getComments()
                : new CommunityPostProperties.CommentsConfig();
        long statementMs = cfg.getStatementTimeoutMs() > 0L ? cfg.getStatementTimeoutMs() : 1_000L;
        long lockMs = cfg.getWriteLockTimeoutMs() > 0L ? cfg.getWriteLockTimeoutMs() : 1_000L;

        if (txManager != null) {
            TransactionTemplate read = new TransactionTemplate(txManager);
            read.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
            read.setReadOnly(true);
            read.setTimeout(toTimeoutSeconds(statementMs, 5));
            this.readTemplate = read;

            TransactionTemplate write = new TransactionTemplate(txManager);
            write.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
            write.setReadOnly(false);
            write.setTimeout(toTimeoutSeconds(lockMs + statementMs, 5));
            this.writeTemplate = write;
        } else {
            this.readTemplate = null;
            this.writeTemplate = null;
        }
    }

    /**
     * 供纯 Mockito 单元测试直接透传执行的无事务管理器实例。
     */
    public static CommentTransactionManager noOp() {
        return new CommentTransactionManager((PlatformTransactionManager) null, new CommunityPostProperties());
    }

    /**
     * 在 {@code REPEATABLE_READ} 只读快照事务内执行查询。
     */
    public <T> T executeRead(Supplier<T> action) {
        if (readTemplate == null) {
            try {
                return action.get();
            } catch (RuntimeException ex) {
                throw CommentSqlExceptionTranslator.translate(ex);
            }
        }
        try {
            return readTemplate.execute(status -> action.get());
        } catch (BusinessException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw CommentSqlExceptionTranslator.translate(ex);
        }
    }

    /**
     * 在 {@code READ_COMMITTED} 写事务内执行落库操作；提交异常映射为 {@code result_unknown}。
     */
    public <T> T executeWrite(Supplier<T> action) {
        if (writeTemplate == null) {
            try {
                if (Thread.currentThread().isInterrupted()) {
                    throw CommentErrorCode.RESULT_UNKNOWN.toException();
                }
                return action.get();
            } catch (RuntimeException ex) {
                throw CommentSqlExceptionTranslator.translate(ex);
            }
        }
        boolean[] bodyCompleted = {false};
        try {
            return writeTemplate.execute(status -> {
                if (Thread.currentThread().isInterrupted()) {
                    status.setRollbackOnly();
                    throw CommentErrorCode.RESULT_UNKNOWN.toException();
                }
                T res = action.get();
                if (Thread.currentThread().isInterrupted()) {
                    status.setRollbackOnly();
                    throw CommentErrorCode.RESULT_UNKNOWN.toException();
                }
                bodyCompleted[0] = true;
                return res;
            });
        } catch (BusinessException ex) {
            throw ex;
        } catch (TransactionException ex) {
            if (bodyCompleted[0]) {
                log.error("评论写事务提交结果未知: {}", ex.getMessage(), ex);
                throw CommentErrorCode.RESULT_UNKNOWN.toException(ex);
            }
            throw CommentSqlExceptionTranslator.translate(ex);
        } catch (RuntimeException ex) {
            throw CommentSqlExceptionTranslator.translate(ex);
        }
    }

    private static int toTimeoutSeconds(long timeoutMs, int minSeconds) {
        long sec = (timeoutMs + 999L) / 1_000L;
        return (int) Math.max(sec, minSeconds);
    }
}
