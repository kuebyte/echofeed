package com.echofeed.post.task;

import com.echofeed.post.config.CommunityPostProperties;
import com.echofeed.post.service.FeedRebuildService;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Feed 倒排与正排定时全量重建任务（薄调度入口，委托 {@link FeedRebuildService} 执行）。
 */
@Component
@RequiredArgsConstructor
public class FeedRebuildTask {

    private final FeedRebuildService feedRebuildService;
    private final CommunityPostProperties properties;

    @Scheduled(
            initialDelayString = "${echofeed.post.feed.initial-delay:30000}",
            fixedDelayString = "${echofeed.post.feed.rebuild-interval:21600000}"
    )
    public void scheduledRebuildAllScenes() {
        if (!properties.getFeed().isEnabled() || !properties.getFeed().isSchedulerEnabled()) {
            return;
        }
        feedRebuildService.rebuildAllConfiguredScenes();
    }
}
