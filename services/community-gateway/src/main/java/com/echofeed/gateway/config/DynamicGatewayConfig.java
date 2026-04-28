package com.echofeed.gateway.config;

import com.echofeed.gateway.constant.CommunityConstants;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 对应 Nacos {@code DYNAMIC_GROUP/dcc-community-gateway.yaml} 的动态热更新配置模型（前缀 {@code echofeed.dcc.gateway}）。
 * <p>
 * 由 {@link GatewayDynamicConfigService} 借助 Spring Boot {@code Binder} 宽松绑定（兼容 camelCase、kebab-case 与 snake_case）
 * 并在预校验通过后原子替换快照，不作为可变 {@code @RefreshScope} Bean 直接注册。
 */
@Data
@ConfigurationProperties(prefix = DynamicGatewayConfig.CONFIG_PREFIX)
public class DynamicGatewayConfig {

    /**
     * Nacos 动态配置统一绑定前缀。
     */
    public static final String CONFIG_PREFIX = "echofeed.dcc.gateway";

    @NotNull
    @Valid
    private CommunityConfig community = CommunityConfig.defaults();

    @NotNull
    @Valid
    private Map<String, @NotNull @Valid ChannelFeedConfig> channels = defaultChannels();

    @NotNull
    @Valid
    private AdmissionConfig admission = AdmissionConfig.defaults();

    @NotNull
    @Valid
    private FallbackConfig fallback = FallbackConfig.defaults();

    @NotNull
    @Valid
    private UploadConfig upload = UploadConfig.defaults();

    /**
     * 构造与 {@code dcc-community-gateway.yaml} 一致的默认配置快照。
     */
    public static DynamicGatewayConfig defaults() {
        return new DynamicGatewayConfig();
    }

    private static Map<String, ChannelFeedConfig> defaultChannels() {
        Map<String, ChannelFeedConfig> map = new LinkedHashMap<>();
        ChannelFeedConfig discover = new ChannelFeedConfig();
        discover.setPageSizeDefault(20);
        discover.setPageSizeMax(50);
        discover.setSessionDurationMinutes(35);
        discover.setLikeRateLimitPerMinute(60);
        map.put(CommunityConstants.SCENE_DISCOVER, discover);

        ChannelFeedConfig featured = new ChannelFeedConfig();
        featured.setPageSizeDefault(10);
        featured.setPageSizeMax(24);
        featured.setSessionDurationMinutes(30);
        featured.setLikeRateLimitPerMinute(30);
        map.put(CommunityConstants.SCENE_FEATURED, featured);
        return map;
    }

    /**
     * 社区 Feed 核心编排与入口热配置。
     */
    @Data
    public static class CommunityConfig {

        @NotBlank
        private String defaultScene = CommunityConstants.SCENE_DISCOVER;

        @NotEmpty
        private List<@NotBlank String> validScenes = new ArrayList<>(List.of(
                CommunityConstants.SCENE_DISCOVER,
                CommunityConstants.SCENE_FEATURED
        ));

        private boolean pinV2Enabled = true;
        private boolean disableScenePolicy = false;

        @Min(1)
        private int noClickExposureThreshold = 3;

        @Min(7)
        @Max(90)
        private int entryClickTtlDays = 30;

        @Min(5)
        @Max(120)
        private int sessionIdleTtlMinutes = 35;

        @Min(1)
        @Max(1000)
        private int feedRecallLimit = 200;

        @Min(1)
        @Max(500)
        private int feedFetchLimit = 100;

        @Min(1)
        @Max(10000)
        private int allPostsLimit = 200;

        @NotNull
        @Valid
        private EntrySettings entry = EntrySettings.defaults();

        @NotNull
        @Valid
        private RankingSettings ranking = RankingSettings.defaults();

        public static CommunityConfig defaults() {
            return new CommunityConfig();
        }
    }

    /**
     * 社区入口展示与红点动态配置。
     */
    @Data
    public static class EntrySettings {

        private boolean enabled = true;
        private String title = "发现广场";
        private List<Long> spaceWhitelistIds = new ArrayList<>();

        @Min(0)
        private long newTagOnlineStartUnix = 0L;

        @Min(0)
        private long newTagGlobalOfflineUnix = 0L;

        public static EntrySettings defaults() {
            return new EntrySettings();
        }
    }

    /**
     * Feed 精排公式权重配置。
     */
    @Data
    public static class RankingSettings {

        @Min(0)
        private int base = 50;

        @Min(0)
        private int pinBonus = 200;

        @Min(0)
        private int recentBonus = 100;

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

        public static RankingSettings defaults() {
            return new RankingSettings();
        }
    }

    /**
     * 单频道分页与互动频率参数。
     */
    @Data
    public static class ChannelFeedConfig {

        @Min(1)
        private int pageSizeDefault = 20;

        @Min(1)
        private int pageSizeMax = 50;

        @Min(0)
        private int sessionDurationMinutes = 35;

        @Min(1)
        private int likeRateLimitPerMinute = 60;
    }

    /**
     * 全局频道准入门禁配置（默认关闭 enabled=false 透传）。
     */
    @Data
    public static class AdmissionConfig {

        private boolean enabled = false;

        @Min(1)
        private int userSpaceCacheTtl = 60;

        @NotNull
        @Valid
        private Map<String, @NotNull @Valid ChannelAdmissionPolicy> channels = defaultAdmissionChannels();

        public static AdmissionConfig defaults() {
            return new AdmissionConfig();
        }

        private static Map<String, ChannelAdmissionPolicy> defaultAdmissionChannels() {
            Map<String, ChannelAdmissionPolicy> map = new LinkedHashMap<>();
            ChannelAdmissionPolicy discover = new ChannelAdmissionPolicy();
            discover.setCommentsEnabled(true);
            map.put(CommunityConstants.SCENE_DISCOVER, discover);

            ChannelAdmissionPolicy featured = new ChannelAdmissionPolicy();
            featured.setControlTimeStart(0);
            featured.setControlTimeEnd(1080);
            featured.setDailyDurationLimitSeconds(1800);
            featured.setCommentsEnabled(true);
            map.put(CommunityConstants.SCENE_FEATURED, featured);
            return map;
        }
    }

    /**
     * 单个频道的准入门禁策略（白名单、开放时段、每日时长上限与频道评论开关）。
     */
    @Data
    public static class ChannelAdmissionPolicy {

        private boolean whitelistEnabled = false;
        private List<Long> spaceWhitelistIds = new ArrayList<>();
        private List<Long> exemptSpaceIds = new ArrayList<>();
        private boolean timeRangeEnabled = false;

        @Min(0)
        @Max(1440)
        private int controlTimeStart = 0;

        @Min(0)
        @Max(1440)
        private int controlTimeEnd = 0;

        private boolean dailyDurationLimitEnabled = false;

        @Min(0)
        private int dailyDurationLimitSeconds = 0;

        private Boolean commentsEnabled;

        /**
         * 缺省（null）时默认允许评论。
         */
        public boolean effectiveCommentsEnabled() {
            return commentsEnabled == null || commentsEnabled;
        }
    }

    /**
     * Feed 高可用降级开关配置。
     */
    @Data
    public static class FallbackConfig {

        private boolean enabled = true;
        private boolean useLocalCache = true;
        private boolean postAllFallbackEnabled = true;

        @Min(1)
        private int localCacheTtlSeconds = 60;

        public static FallbackConfig defaults() {
            return new FallbackConfig();
        }
    }

    /**
     * 媒体直传预签名白名单热配置。
     */
    @Data
    public static class UploadConfig {

        @Min(1)
        private long maxFileSize = 104_857_600L;

        @Min(1)
        private long presignTtlSeconds = 900L;

        @NotEmpty
        private List<@NotBlank String> allowedContentTypes = new ArrayList<>(List.of(
                "image/jpeg",
                "image/png",
                "image/webp",
                "image/gif",
                "video/mp4",
                "video/quicktime",
                "video/webm"
        ));

        public static UploadConfig defaults() {
            return new UploadConfig();
        }
    }
}
