package com.echofeed.pool.config;

import com.echofeed.pool.constant.PoolConstants;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 内容池运行期热更新动态配置模型，对应 Nacos {@code DYNAMIC_GROUP/dcc-community-pool.yaml}（前缀 {@code echofeed.dcc.pool}）。
 * <p>
 * 基于 Spring Boot {@code Binder} 标准宽松绑定（原生兼容 camelCase、kebab-case 与 snake_case）与标准
 * {@link Duration} 类型，由 {@link PoolDynamicConfigService} 预校验通过后原子替换快照。
 */
@Data
@ConfigurationProperties(prefix = PoolDynamicConfig.CONFIG_PREFIX)
public class PoolDynamicConfig {

    /**
     * Nacos 动态配置统一绑定前缀。
     */
    public static final String CONFIG_PREFIX = "echofeed.dcc.pool";

    @NotNull
    @Valid
    private PostDynamicConfig post = new PostDynamicConfig();

    @NotNull
    @Valid
    private CommunityDynamicConfig community = new CommunityDynamicConfig();

    @NotNull
    @Valid
    private RankingDynamicConfig ranking = new RankingDynamicConfig();

    @NotNull
    @Valid
    private ChannelControlDynamicConfig channelControl = new ChannelControlDynamicConfig();

    /**
     * 构造包含全量默认值的安全初始快照。
     */
    public static PoolDynamicConfig defaults() {
        return new PoolDynamicConfig();
    }

    /**
     * 返回置顶默认有效期（标准 {@link Duration}，原生支持 "72h"、"30m"、"PT72H" 等格式），非法或空值回退 72h。
     */
    public Duration resolvePinDuration() {
        if (post == null || post.getPinDuration() == null
                || post.getPinDuration().isZero() || post.getPinDuration().isNegative()) {
            return PoolConstants.DEFAULT_PIN_DURATION;
        }
        return post.getPinDuration();
    }

    /**
     * 解析当日浏览时长上限阈值（秒），未配置或非正值回退 1800s。
     */
    public long resolveDurationLockThreshold() {
        if (community != null && community.getDurationLockThreshold() != null && community.getDurationLockThreshold() > 0) {
            return community.getDurationLockThreshold();
        }
        return PoolConstants.DEFAULT_DURATION_LOCK_THRESHOLD;
    }

    /**
     * 返回动态配置中去重且非空的有效场景列表；若未配置则返回空列表（由调用方回落静态配置）。
     */
    public List<String> resolveValidScenes() {
        if (community == null || community.getValidScenes() == null || community.getValidScenes().isEmpty()) {
            return List.of();
        }
        Set<String> seen = new LinkedHashSet<>();
        for (String scene : community.getValidScenes()) {
            if (scene != null && !scene.trim().isEmpty()) {
                seen.add(scene.trim());
            }
        }
        return new ArrayList<>(seen);
    }

    /**
     * 判断动态配置是否显式配置了 {@code browse_duration_scenes}，以及目标场景是否在其中。
     */
    public Boolean isBrowseDurationSceneEnabledOverride(String scene) {
        if (community == null || community.getBrowseDurationScenes() == null) {
            return null;
        }
        String trimmed = scene == null ? "" : scene.trim();
        return community.getBrowseDurationScenes().stream()
                .filter(s -> s != null && !s.isBlank())
                .map(String::trim)
                .anyMatch(trimmed::equals);
    }

    /**
     * 判断动态配置是否显式配置了 {@code sync_like_from_track_scenes}，以及目标场景是否在其中。
     */
    public Boolean isSyncLikeFromTrackOverride(String scene) {
        if (community == null || community.getSyncLikeFromTrackScenes() == null) {
            return null;
        }
        String trimmed = scene == null ? "" : scene.trim();
        return community.getSyncLikeFromTrackScenes().stream()
                .filter(s -> s != null && !s.isBlank())
                .map(String::trim)
                .anyMatch(trimmed::equals);
    }

    /**
     * 判断指定场景在 CST 当日第 {@code minutesFromMidnight} 分钟是否处于浏览时长静默丢弃窗口内（闭区间）。
     */
    public boolean isSceneBrowseInControlWindow(String scene, int minutesFromMidnight) {
        if (channelControl == null || !channelControl.isEnabled() || channelControl.getChannels() == null) {
            return false;
        }
        String trimmed = scene == null ? "" : scene.trim();
        ChannelControlWindow window = channelControl.getChannels().get(trimmed);
        if (window == null || window.getControlTimeEnd() < window.getControlTimeStart()) {
            return false;
        }
        return minutesFromMidnight >= window.getControlTimeStart()
                && minutesFromMidnight <= window.getControlTimeEnd();
    }

    /**
     * 返回非空的排序权重配置（若动态配置缺省该块则回落默认权重）。
     */
    public RankingDynamicConfig resolveRanking() {
        return ranking != null ? ranking : new RankingDynamicConfig();
    }

    /**
     * 帖子动态配置（post 块）。
     */
    @Data
    public static class PostDynamicConfig {

        @NotNull
        private Duration pinDuration = PoolConstants.DEFAULT_PIN_DURATION;

        @AssertTrue(message = "置顶有效期 pinDuration 必须大于 0")
        public boolean isPinDurationPositive() {
            return pinDuration != null && !pinDuration.isZero() && !pinDuration.isNegative();
        }
    }

    /**
     * 社区动态配置（community 块）。
     */
    @Data
    public static class CommunityDynamicConfig {

        private List<@NotBlank String> validScenes;

        @NotNull
        @Min(1)
        private Long durationLockThreshold = PoolConstants.DEFAULT_DURATION_LOCK_THRESHOLD;

        private List<String> browseDurationScenes;
        private List<String> syncLikeFromTrackScenes;
    }

    /**
     * 推荐排序动态权重配置（ranking 块，默认值与 {@code dcc-community-pool.yaml} 一致）。
     */
    @Data
    public static class RankingDynamicConfig {

        @Min(0)
        private int base = 50;

        @Min(0)
        private int pinBonus = 200;

        @Min(0)
        private int recentBonus = 100;

        @Min(1)
        private int noClickExposureThreshold = 3;

        @Max(0)
        private int noClickPenalty = -80;

        @Max(0)
        private int readPenalty = -500;

        @Min(1)
        private int minValidView = 10;

        @DecimalMin("0.0")
        private double recentBoostLimit = 70.0;

        @Min(1)
        private int recentBoostCapHr = 24;

        @DecimalMin("0.0")
        private double longTermBoostLimit = 20.0;

        @Min(1)
        private int longTermBoundaryHr = 168;

        @Min(1)
        private int pinEffectiveHr = 24;
    }

    /**
     * 频道浏览时长静默窗口控制配置（channel_control 块）。
     */
    @Data
    public static class ChannelControlDynamicConfig {

        private boolean enabled = false;

        @NotNull
        @Valid
        private Map<String, @NotNull @Valid ChannelControlWindow> channels = new LinkedHashMap<>();
    }

    /**
     * 单频道静默时间窗（距当日 CST 零点的分钟数，闭区间；{@code controlTimeEnd < controlTimeStart} 表示窗口关闭）。
     */
    @Data
    public static class ChannelControlWindow {

        @Min(0)
        @Max(1440)
        private int controlTimeStart = 0;

        @Min(-1)
        @Max(1440)
        private int controlTimeEnd = -1;
    }
}
