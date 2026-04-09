package com.echofeed.post.manager;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.function.Supplier;

/**
 * 事务边界与 {@code afterCommit} 副作用调度助手：
 * <ul>
 *     <li>将外部 RPC 前置到事务外，缩短数据库持锁时长；</li>
 *     <li>保证 Redis 缓存淘汰、用户点赞集合同步与 Kafka 事件推送仅在事务成功提交后触发，事务回滚时不产生脏副作用；</li>
 *     <li>兼容纯单元测试无 Spring 事务管理器的运行场景（自动降级为直接执行）。</li>
 * </ul>
 */
@Slf4j
@Component
public class PostTransactionHelper {

    private final TransactionTemplate transactionTemplate;

    @Autowired
    public PostTransactionHelper(ObjectProvider<TransactionTemplate> transactionTemplateProvider) {
        this(transactionTemplateProvider != null ? transactionTemplateProvider.getIfAvailable() : null);
    }

    public PostTransactionHelper(TransactionTemplate transactionTemplate) {
        this.transactionTemplate = transactionTemplate;
    }

    /**
     * 供单元测试构造无事务直通助手。
     */
    public static PostTransactionHelper noOp() {
        return new PostTransactionHelper((TransactionTemplate) null);
    }

    /**
     * 在编程式事务中执行有返回值的数据库写入操作。
     */
    public <T> T execute(Supplier<T> action) {
        if (transactionTemplate == null) {
            return action.get();
        }
        return transactionTemplate.execute(status -> action.get());
    }

    /**
     * 在编程式事务中执行无返回值的数据库写入操作。
     */
    public void executeVoid(Runnable action) {
        if (transactionTemplate == null) {
            action.run();
            return;
        }
        transactionTemplate.executeWithoutResult(status -> action.run());
    }

    /**
     * 注册事务提交后副作用回调：
     * 若当前线程处于活跃事务中，则在 {@code afterCommit} 阶段执行；否则立即安全执行。
     */
    public void afterCommit(Runnable action) {
        if (action == null) {
            return;
        }
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    runSafely(action);
                }
            });
            return;
        }
        runSafely(action);
    }

    private void runSafely(Runnable action) {
        try {
            action.run();
        } catch (Exception ex) {
            log.warn("afterCommit 副作用执行异常（已隔离避免影响主响应）: {}", ex.getMessage(), ex);
        }
    }
}
