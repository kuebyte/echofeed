package com.echofeed.post.task;

import com.echofeed.post.config.CommunityPostProperties;
import com.echofeed.post.service.OutboxPublishService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Outbox 发件箱事件定时投递任务（薄调度入口，委托 {@link OutboxPublishService} 执行）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxPublishTask {

    private final OutboxPublishService outboxPublishService;
    private final CommunityPostProperties properties;

    @Scheduled(fixedDelayString = "${echofeed.post.outbox.scan-interval:2000}")
    public void scheduledTick() {
        if (!properties.getOutbox().isEnabled()) {
            return;
        }
        try {
            outboxPublishService.runOnce();
        } catch (Exception ex) {
            log.error("[outbox-publisher] 定时扫描派发异常: {}", ex.getMessage(), ex);
        }
    }
}
