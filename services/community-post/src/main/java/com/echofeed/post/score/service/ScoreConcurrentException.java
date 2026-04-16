package com.echofeed.post.score.service;

/**
 * 积分对账并发冲突异常：当账本幂等键已存在或状态行乐观锁 version 不匹配时抛出，触发事务整体回滚并交由退避重试处理。
 */
public class ScoreConcurrentException extends RuntimeException {

    public ScoreConcurrentException(String message) {
        super(message);
    }
}
