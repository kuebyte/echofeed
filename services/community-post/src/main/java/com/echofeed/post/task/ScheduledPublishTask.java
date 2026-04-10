package com.echofeed.post.task;

import com.echofeed.post.config.DynamicPostConfigService;
import com.echofeed.post.service.ScheduledPublishService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 帖子定时发布后台扫描任务（薄调度入口，受动态配置开关控制，委托 {@link ScheduledPublishService} 执行）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ScheduledPublishTask {

    private final ScheduledPublishService scheduledPublishService;
    private final DynamicPostConfigService dynamicConfigService;

    @Scheduled(fixedDelayString = "${echofeed.post.scheduled-publish.scan-interval:5000}")
    public void scheduledTick() {
        if (!dynamicConfigService.isScheduledPublishEnabled()) {
            return;
        }
        try {
            scheduledPublishService.runOnce();
        } catch (Exception ex) {
            log.error("[scheduled-publish] 定时扫描调度异常: {}", ex.getMessage(), ex);
        }
    }
}
