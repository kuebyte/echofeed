package com.echofeed.collector.mq;

import java.util.Collections;
import java.util.List;

/**
 * 埋点事件多 Topic 批量异步投递抽象接口，便于业务层解耦底层 Kafka 实现及离线单元测试替换。
 */
public interface EventTopicProducer {

    /**
     * 批量并发向指定 Kafka Topic 投递一组 JSON 事件载荷，并统一等待批次确认结果。
     *
     * @param topic    目标 Kafka Topic 名称
     * @param messages 待投递的 JSON 字符串列表
     * @return 批次投递统计结果（包含总数、成功数、失败数及首个异常）
     */
    BatchPublishResult produceBatch(String topic, List<String> messages);

    /**
     * 投递单条事件消息的便捷方法。
     */
    default BatchPublishResult produce(String topic, String message) {
        return produceBatch(topic, Collections.singletonList(message));
    }

    /**
     * 单批次 Kafka 异步投递汇总结果。
     *
     * @param totalCount   本批次总消息数
     * @param successCount 确认成功消息数
     * @param failureCount 失败或超时消息数
     * @param firstFailure 本批次首个失败异常（全部成功时为 {@code null}）
     */
    record BatchPublishResult(int totalCount, int successCount, int failureCount, Throwable firstFailure) {

        /**
         * 空批次成功结果单例
         */
        public static final BatchPublishResult EMPTY = new BatchPublishResult(0, 0, 0, null);

        /**
         * 判断本批次消息是否全部投递成功。
         */
        public boolean allSucceeded() {
            return failureCount == 0;
        }
    }
}
