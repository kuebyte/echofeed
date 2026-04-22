package com.echofeed.post.comment.manager;

import com.echofeed.post.comment.constant.CommentConstants;
import com.echofeed.post.comment.dto.CommentSettingsSnapshot;
import com.echofeed.post.config.CommunityPostProperties;
import com.echofeed.post.config.DynamicPostConfigService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

/**
 * 评论运行参数聚合管理器：统一融合静态配置 {@link CommunityPostProperties} 与 Nacos 动态热配置 {@link DynamicPostConfigService}。
 */
@Component
public class CommentSettingsManager {

    private final CommunityPostProperties properties;
    private final DynamicPostConfigService dynamicConfigService;
    private final FeaturedAnonymousIdentityManager anonymousIdentityManager;

    @Autowired
    public CommentSettingsManager(
            CommunityPostProperties properties,
            DynamicPostConfigService dynamicConfigService,
            FeaturedAnonymousIdentityManager anonymousIdentityManager
    ) {
        this.properties = properties != null ? properties : new CommunityPostProperties();
        this.dynamicConfigService = dynamicConfigService;
        this.anonymousIdentityManager = anonymousIdentityManager != null
                ? anonymousIdentityManager
                : new FeaturedAnonymousIdentityManager(this.properties, dynamicConfigService);
    }

    /**
     * 供单元测试构造。
     */
    public CommentSettingsManager(CommunityPostProperties properties, DynamicPostConfigService dynamicConfigService) {
        this(properties, dynamicConfigService, new FeaturedAnonymousIdentityManager(properties, dynamicConfigService));
    }

    /**
     * 获取指定场景当前的评论分页、正文上限、游标 TTL 及管理端边界配置快照。
     */
    public CommentSettingsSnapshot settingsFor(String scene) {
        CommunityPostProperties.CommentsConfig cfg = commentsConfig();
        FeaturedAnonymousIdentityManager.SceneRuntime runtime = anonymousIdentityManager.resolveSceneRuntime(scene);
        boolean featured = CommentConstants.SCENE_FEATURED.equals(scene);

        int rootPageSize = featured
                ? CommentConstants.FEATURED_ROOT_PAGE_SIZE
                : positiveOrDefault(cfg.getRootPageSize(), 20);
        int replyPageSize = positiveOrDefault(cfg.getReplyPageSize(), 100);
        int contentMax = featured
                ? CommentConstants.FEATURED_CONTENT_MAX_GRAPHEMES
                : positiveOrDefault(cfg.getContentMaxCodepoints(), 1000);
        long cursorTtlSec = cfg.getCursorTtlSeconds() > 0L ? cfg.getCursorTtlSeconds() : 900L;

        CommunityPostProperties.AdminConfig admin = cfg.getAdmin() != null
                ? cfg.getAdmin()
                : new CommunityPostProperties.AdminConfig();
        int adminMaxPage = positiveOrDefault(admin.getMaxPage(), 1000);
        int adminMaxPageSize = positiveOrDefault(admin.getMaxPageSize(), 100);
        int adminMaxKeyword = positiveOrDefault(admin.getMaxKeywordGraphemes(), 100);

        return new CommentSettingsSnapshot(
                runtime.submitEnabled(),
                !runtime.enabled(),
                rootPageSize,
                replyPageSize,
                contentMax,
                Duration.ofSeconds(cursorTtlSec),
                adminMaxPage,
                adminMaxPageSize,
                adminMaxKeyword
        );
    }

    public FeaturedAnonymousIdentityManager.SceneRuntime resolveSceneRuntime(String scene) {
        return anonymousIdentityManager.resolveSceneRuntime(scene);
    }

    public int createRateLimitPerMinute() {
        if (dynamicConfigService != null) {
            return dynamicConfigService.getCreateCommentRateLimitPerMinute();
        }
        return positiveOrDefault(commentsConfig().getRateLimit().getCreatePerUserPerMinute(), 10);
    }

    public int likeRateLimitPerMinute() {
        if (dynamicConfigService != null) {
            return dynamicConfigService.getLikeCommentRateLimitPerMinute();
        }
        return positiveOrDefault(commentsConfig().getRateLimit().getLikePerUserPerMinute(), 120);
    }

    public long opportunityLockTtlMs() {
        long ttl = commentsConfig().getOpportunityLockTtlMs();
        return ttl > 0L ? ttl : 5_000L;
    }

    public Duration auditTotalTimeout() {
        long ms = commentsConfig().getAudit().getTotalTimeoutMs();
        return Duration.ofMillis(ms > 0L ? ms : 3_000L);
    }

    public Duration finalizeReserve() {
        long ms = commentsConfig().getFinalizeReserveMs();
        return Duration.ofMillis(ms >= 0L ? ms : 500L);
    }

    public Instant computeRequestDeadline() {
        long ms = commentsConfig().getRequestTimeoutMs();
        return Instant.now().plusMillis(ms > 0L ? ms : 4_000L);
    }

    public int requestBodyMaxBytes() {
        int max = commentsConfig().getRequestBodyMaxBytes();
        return max > 0 ? max : 65_536;
    }

    public String auditPolicyVersion(String scene) {
        FeaturedAnonymousIdentityManager.SceneRuntime runtime = anonymousIdentityManager.resolveSceneRuntime(scene);
        if (runtime != null && runtime.policyVersion() != null && !runtime.policyVersion().isBlank()) {
            return runtime.policyVersion();
        }
        String fallback = commentsConfig().getAudit().getPolicyVersion();
        return (fallback != null && !fallback.isBlank()) ? fallback.trim() : "v1";
    }

    private CommunityPostProperties.CommentsConfig commentsConfig() {
        return properties.getComments() != null
                ? properties.getComments()
                : new CommunityPostProperties.CommentsConfig();
    }

    private static int positiveOrDefault(int value, int fallback) {
        return value > 0 ? value : fallback;
    }
}
