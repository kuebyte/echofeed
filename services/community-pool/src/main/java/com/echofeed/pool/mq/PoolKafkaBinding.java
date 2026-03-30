package com.echofeed.pool.mq;

import com.echofeed.pool.config.PoolProperties;
import com.echofeed.pool.constant.PoolConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 为 {@code @KafkaListener} SpEL 表达式提供规范化的 Topic 与 Consumer Group 绑定访问器，
 * 避免 YAML 列表属性与 Bean 名称差异导致的占位符解析失败。
 */
@Component("poolKafkaBinding")
@RequiredArgsConstructor
public class PoolKafkaBinding {

    private final PoolProperties poolProperties;

    public String[] postEventTopics() {
        String[] topics = poolProperties.getKafka().getPostEventConsumer().resolvedTopicsArray();
        return topics.length > 0 ? topics : new String[]{PoolConstants.DEFAULT_POST_EVENTS_TOPIC};
    }

    public String postEventGroupId() {
        String group = poolProperties.getKafka().getPostEventConsumer().getGroupId();
        return (group != null && !group.isBlank()) ? group.trim() : PoolConstants.DEFAULT_POST_EVENT_GROUP;
    }

    public String[] reportEventTopics() {
        String[] topics = poolProperties.getKafka().getReportEventConsumer().resolvedTopicsArray();
        return topics.length > 0 ? topics : new String[]{PoolConstants.DEFAULT_TRACK_EVENTS_TOPIC};
    }

    public String reportEventGroupId() {
        String group = poolProperties.getKafka().getReportEventConsumer().getGroupId();
        return (group != null && !group.isBlank()) ? group.trim() : PoolConstants.DEFAULT_REPORT_EVENT_GROUP;
    }
}
