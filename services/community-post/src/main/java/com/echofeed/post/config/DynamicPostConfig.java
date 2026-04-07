package com.echofeed.post.config;

import com.echofeed.post.constant.PostConstants;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Nacos {@code DYNAMIC_GROUP/dcc-community-post.yaml} 原生动态配置快照模型（绑定前缀：{@code echofeed.dcc.post}）。
 * <p>
 * 依赖 Spring Boot {@link org.springframework.boot.context.properties.bind.Binder} 宽松绑定，
 * 同时兼容 kebab-case / snake_case / camelCase 键名与标准 {@link Duration} 格式（如 {@code 72h}、{@code 5s}、{@code PT2M}）。
 * 不直接注册为 {@code @RefreshScope} Bean，而是由 {@link DynamicPostConfigService} 在预校验通过后原子切换快照，
 * 避免非法热配置破坏线上可用实例。
 */
@Data
@ConfigurationProperties(prefix = DynamicPostConfig.PREFIX)
public class DynamicPostConfig {

    /**
     * 动态配置统一绑定前缀（与 Nacos {@code DYNAMIC_GROUP/dcc-community-post.yaml} 保持一致）。
     */
    public static final String PREFIX = "echofeed.dcc.post";

    @Valid
    @NotNull(message = "post 配置段不能为空")
    private PostSection post = new PostSection();

    /**
     * 可选顶层置顶有效期简写（兼容扁平写法 {@code echofeed.dcc.post.pin-duration}）。
     */
    private Duration pinDuration;

    @Valid
    @NotNull(message = "commentAudit 配置段不能为空")
    private CommentAuditSection commentAudit = new CommentAuditSection();

    @Valid
    @NotNull(message = "rateLimit 配置段不能为空")
    private RateLimitSection rateLimit = new RateLimitSection();

    @Valid
    @NotNull(message = "scheduledPublish 配置段不能为空")
    private ScheduledPublishSection scheduledPublish = new ScheduledPublishSection();

    @Valid
    @NotNull(message = "communityComments 配置段不能为空")
    private CommunityCommentsSection communityComments = new CommunityCommentsSection();

    public static DynamicPostConfig defaults() {
        return new DynamicPostConfig();
    }

    @AssertTrue(message = "pinDuration 必须大于 0")
    public boolean isTopLevelPinDurationValid() {
        return pinDuration == null || (!pinDuration.isZero() && !pinDuration.isNegative());
    }

    @Data
    public static class PostSection {

        @NotNull(message = "post.pinDuration 不能为空")
        private Duration pinDuration = PostConstants.DEFAULT_PIN_DURATION;

        @AssertTrue(message = "post.pinDuration 必须大于 0")
        public boolean isPinDurationPositive() {
            return pinDuration == null || (!pinDuration.isZero() && !pinDuration.isNegative());
        }
    }

    @Data
    public static class CommentAuditSection {

        @NotBlank(message = "commentAudit.provider 不能为空")
        @Pattern(regexp = "(?i)^\\s*(local|http)\\s*$", message = "commentAudit.provider 仅支持 local 或 http")
        private String provider = "local";

        @NotNull(message = "commentAudit.defaultAllow 不能为空")
        private Boolean defaultAllow = Boolean.TRUE;

        @NotNull(message = "commentAudit.blockedWords 不能为 null")
        private List<String> blockedWords = new ArrayList<>();
    }

    @Data
    public static class RateLimitSection {

        @NotNull(message = "rateLimit.createCommentPerUserPerMinute 不能为空")
        @Min(value = 1, message = "rateLimit.createCommentPerUserPerMinute 必须 >= 1")
        @Max(value = 100_000, message = "rateLimit.createCommentPerUserPerMinute 不能超过 100000")
        private Integer createCommentPerUserPerMinute = 10;

        @NotNull(message = "rateLimit.likeCommentPerUserPerMinute 不能为空")
        @Min(value = 1, message = "rateLimit.likeCommentPerUserPerMinute 必须 >= 1")
        @Max(value = 100_000, message = "rateLimit.likeCommentPerUserPerMinute 不能超过 100000")
        private Integer likeCommentPerUserPerMinute = 120;

        @NotNull(message = "rateLimit.likePostPerUserPerMinute 不能为空")
        @Min(value = 1, message = "rateLimit.likePostPerUserPerMinute 必须 >= 1")
        @Max(value = 100_000, message = "rateLimit.likePostPerUserPerMinute 不能超过 100000")
        private Integer likePostPerUserPerMinute = 60;
    }

    @Data
    public static class ScheduledPublishSection {

        @NotNull(message = "scheduledPublish.enabled 不能为空")
        private Boolean enabled = Boolean.TRUE;

        @NotNull(message = "scheduledPublish.scanInterval 不能为空")
        private Duration scanInterval = Duration.ofSeconds(5);

        @AssertTrue(message = "scheduledPublish.scanInterval 必须大于 0")
        public boolean isScanIntervalPositive() {
            return scanInterval == null || (!scanInterval.isZero() && !scanInterval.isNegative());
        }
    }

    @Data
    public static class CommunityCommentsSection {

        @NotNull(message = "communityComments.scenes 不能为 null")
        private Map<String, @NotNull(message = "scene 配置不能为空") @Valid SceneCommentConfig> scenes = defaultScenes();

        public static Map<String, SceneCommentConfig> defaultScenes() {
            Map<String, SceneCommentConfig> map = new LinkedHashMap<>();
            map.put(PostConstants.SCENE_DISCOVER, SceneCommentConfig.defaultScene());
            map.put(PostConstants.SCENE_FEATURED, SceneCommentConfig.defaultScene());
            return map;
        }
    }

    @Data
    public static class SceneCommentConfig {

        @NotNull(message = "scene.enabled 不能为空")
        private Boolean enabled = Boolean.TRUE;

        @NotNull(message = "scene.submitEnabled 不能为空")
        private Boolean submitEnabled = Boolean.TRUE;

        @NotBlank(message = "scene.policyVersion 不能为空")
        private String policyVersion = "v1";

        @Valid
        @NotNull(message = "scene.anonymousIdentity 不能为空")
        private AnonymousIdentityPool anonymousIdentity = AnonymousIdentityPool.defaults();

        public static SceneCommentConfig defaultScene() {
            return new SceneCommentConfig();
        }
    }

    @Data
    public static class AnonymousIdentityPool {

        @NotNull(message = "anonymousIdentity.atmosphereWords 不能为 null")
        private List<String> atmosphereWords = new ArrayList<>(List.of("清风", "微光", "晨露", "松影"));

        @NotNull(message = "anonymousIdentity.actionWords 不能为 null")
        private List<String> actionWords = new ArrayList<>(List.of("漫步", "倾听", "思考", "探索"));

        @NotNull(message = "anonymousIdentity.celestialWords 不能为 null")
        private List<String> celestialWords = new ArrayList<>(List.of("星河", "流云", "朝阳", "新月"));

        @NotNull(message = "anonymousIdentity.neutralRoles 不能为 null")
        private List<String> neutralRoles = new ArrayList<>(List.of("旅人", "读者", "创作者", "观察者"));

        @NotNull(message = "anonymousIdentity.prohibitedCombinations 不能为 null")
        private List<String> prohibitedCombinations = new ArrayList<>();

        @NotNull(message = "anonymousIdentity.avatarPool 不能为 null")
        private List<String> avatarPool = new ArrayList<>();

        public static AnonymousIdentityPool defaults() {
            return new AnonymousIdentityPool();
        }
    }
}
