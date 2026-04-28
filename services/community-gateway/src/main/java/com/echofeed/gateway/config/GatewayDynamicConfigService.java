package com.echofeed.gateway.config;

import com.echofeed.gateway.constant.CommunityConstants;
import com.echofeed.gateway.model.EntryNacosConfig;
import com.echofeed.gateway.model.ScoringWeights;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.BindResult;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.cloud.context.environment.EnvironmentChangeEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/**
 * 网关动态配置门面：基于 Spring Cloud Alibaba 原生 {@link EnvironmentChangeEvent} 与 Spring Boot {@link Binder}
 * 安全热刷新 {@code echofeed.dcc.gateway} 配置快照。
 * <p>
 * 每次刷新先绑定为独立候选对象并通过 Jakarta {@link Validator} 预校验，仅校验全过时才原子替换
 * {@link AtomicReference} 快照；若绑定异常或参数非法，则记录告警并完整保留上一份有效快照，杜绝非法热配置引发服务不可用。
 */
@Slf4j
@Service
public class GatewayDynamicConfigService {

    /**
     * 绑定的动态配置统一前缀。
     */
    public static final String CONFIG_PREFIX = DynamicGatewayConfig.CONFIG_PREFIX;

    private static final int DEFAULT_DURATION_LOCK_THRESHOLD_SECONDS = 1800;
    private static final int DEFAULT_USER_SPACE_CACHE_TTL_SECONDS = 60;
    private static final int DEFAULT_DISCOVER_PAGE_SIZE = 20;
    private static final int DEFAULT_DISCOVER_PAGE_SIZE_MAX = 50;
    private static final int DEFAULT_FEATURED_PAGE_SIZE = 10;
    private static final int DEFAULT_FEATURED_PAGE_SIZE_MAX = 24;
    private static final int DEFAULT_DISCOVER_LIKE_RATE_LIMIT = 60;
    private static final int DEFAULT_FEATURED_LIKE_RATE_LIMIT = 30;
    private static final int DEFAULT_FEED_RECALL_LIMIT = 200;
    private static final int MAX_FEED_RECALL_LIMIT = 1000;
    private static final int DEFAULT_ALL_POSTS_LIMIT = 200;
    private static final int MAX_ALL_POSTS_LIMIT = 10000;
    private static final int DEFAULT_NO_CLICK_THRESHOLD = 3;
    private static final int DEFAULT_SESSION_IDLE_TTL_MINUTES = 35;
    private static final int DEFAULT_ENTRY_CLICK_TTL_DAYS = 30;

    private final Environment environment;
    private final Validator validator;
    private final AtomicReference<DynamicGatewayConfig> snapshot;
    private final AtomicLong version = new AtomicLong(0L);
    private final AtomicReference<Instant> lastUpdatedAt = new AtomicReference<>();

    @Autowired
    public GatewayDynamicConfigService(
            Environment environment,
            ObjectProvider<Validator> validatorProvider
    ) {
        this(environment, resolveValidator(validatorProvider), DynamicGatewayConfig.defaults(), true);
    }

    /**
     * 显式传入 {@link Environment} 与 {@link Validator} 构造（供单测与定制装配使用）。
     */
    public GatewayDynamicConfigService(Environment environment, Validator validator) {
        this(environment, validator != null ? validator : defaultValidator(), DynamicGatewayConfig.defaults(), true);
    }

    private GatewayDynamicConfigService(
            Environment environment,
            Validator validator,
            DynamicGatewayConfig initialSnapshot,
            boolean loadFromEnvironment
    ) {
        this.environment = environment;
        this.validator = validator != null ? validator : defaultValidator();
        this.snapshot = new AtomicReference<>(
                initialSnapshot != null ? initialSnapshot : DynamicGatewayConfig.defaults()
        );
        if (loadFromEnvironment && this.environment != null) {
            refreshFromEnvironment(this.environment);
        }
    }

    /**
     * 基于指定 {@link Environment} 构建并执行初始绑定校验（供单元测试使用）。
     */
    public static GatewayDynamicConfigService fromEnvironment(Environment environment) {
        return new GatewayDynamicConfigService(environment, defaultValidator());
    }

    /**
     * 直接基于本地默认或指定快照构造（供不依赖环境的纯单元测试使用）。
     */
    public static GatewayDynamicConfigService inMemory(DynamicGatewayConfig initial) {
        DynamicGatewayConfig effective = initial != null ? initial : DynamicGatewayConfig.defaults();
        return new GatewayDynamicConfigService(null, defaultValidator(), effective, false);
    }

    /**
     * 监听 Spring Cloud 原生环境变更事件，仅当变更键命中 {@code echofeed.dcc.gateway} 前缀时触发预校验热刷新。
     */
    @EventListener
    public void onEnvironmentChange(EnvironmentChangeEvent event) {
        if (event == null || !matchesPrefix(event.getKeys(), CONFIG_PREFIX)) {
            return;
        }
        refreshFromEnvironment();
    }

    /**
     * 从当前 Spring {@link Environment} 重新绑定并预校验动态配置快照。
     *
     * @return 校验通过并成功刷新返回 {@code true}；绑定失败或校验不通过时保留旧快照并返回 {@code false}
     */
    public boolean refreshFromEnvironment() {
        return refreshFromEnvironment(this.environment);
    }

    /**
     * 从指定 {@link Environment} 绑定并预校验动态配置快照。
     *
     * @param sourceEnvironment 属性来源环境
     * @return 校验通过并成功刷新返回 {@code true}；否则保留旧快照并返回 {@code false}
     */
    public boolean refreshFromEnvironment(Environment sourceEnvironment) {
        if (sourceEnvironment == null) {
            log.warn("[gateway-dcc] Environment 为空，跳过热刷新并保留上一有效快照 (prefix={})", CONFIG_PREFIX);
            return false;
        }
        DynamicGatewayConfig candidate;
        try {
            BindResult<DynamicGatewayConfig> bound = Binder.get(sourceEnvironment)
                    .bind(CONFIG_PREFIX, Bindable.of(DynamicGatewayConfig.class));
            candidate = bound.orElseGet(DynamicGatewayConfig::defaults);
        } catch (BindException ex) {
            log.error("[gateway-dcc] 动态配置绑定失败，拒绝覆盖并保留上一有效快照 (prefix={}): {}",
                    CONFIG_PREFIX, describeCause(ex));
            return false;
        } catch (RuntimeException ex) {
            log.error("[gateway-dcc] 动态配置读取异常，拒绝覆盖并保留上一有效快照 (prefix={}): {}",
                    CONFIG_PREFIX, ex.getMessage(), ex);
            return false;
        }
        return applyValidatedSnapshot(candidate, "environment");
    }

    /**
     * 校验并原子替换当前内存快照（供单测与回放场景使用；非法配置将被拒绝并保留旧快照）。
     */
    public boolean updateSnapshot(DynamicGatewayConfig candidate) {
        return applyValidatedSnapshot(candidate, "snapshot");
    }

    private boolean applyValidatedSnapshot(DynamicGatewayConfig candidate, String source) {
        if (candidate == null) {
            log.error("[gateway-dcc] 候选动态配置快照为空，拒绝覆盖并保留上一有效快照 (source={})", source);
            return false;
        }
        Set<ConstraintViolation<DynamicGatewayConfig>> violations = validator.validate(candidate);
        if (!violations.isEmpty()) {
            String details = violations.stream()
                    .map(v -> v.getPropertyPath() + " " + v.getMessage())
                    .sorted()
                    .collect(Collectors.joining("; "));
            log.error("[gateway-dcc] 动态配置预校验失败，拒绝覆盖并保留上一有效快照 (prefix={}, source={}): {}",
                    CONFIG_PREFIX, source, details);
            return false;
        }
        snapshot.set(candidate);
        long newVersion = version.incrementAndGet();
        lastUpdatedAt.set(Instant.now());
        log.info("[gateway-dcc] 动态配置快照已原子刷新 (prefix={}, source={}, version={}, defaultScene={}, recallLimit={}, admissionEnabled={})",
                CONFIG_PREFIX,
                source,
                newVersion,
                candidate.getCommunity().getDefaultScene(),
                candidate.getCommunity().getFeedRecallLimit(),
                candidate.getAdmission().isEnabled());
        return true;
    }

    /**
     * 无锁读取当前生效的动态配置快照（与 {@link #get()} / {@link #getSnapshot()} 等价）。
     */
    public DynamicGatewayConfig current() {
        return getSnapshot();
    }

    /**
     * 无锁读取当前生效的动态配置快照（兼容容器式调用习惯）。
     */
    public DynamicGatewayConfig get() {
        return getSnapshot();
    }

    /**
     * 无锁读取当前生效的动态配置快照。
     */
    public DynamicGatewayConfig getSnapshot() {
        DynamicGatewayConfig cfg = snapshot.get();
        return cfg != null ? cfg : DynamicGatewayConfig.defaults();
    }

    public long getVersion() {
        return version.get();
    }

    public Instant getLastUpdatedAt() {
        return lastUpdatedAt.get();
    }

    public DynamicGatewayConfig.CommunityConfig getCommunity() {
        DynamicGatewayConfig.CommunityConfig cfg = getSnapshot().getCommunity();
        return cfg != null ? cfg : DynamicGatewayConfig.CommunityConfig.defaults();
    }

    public String getDefaultScene() {
        String s = getCommunity().getDefaultScene();
        return (s != null && !s.isBlank()) ? s.trim() : CommunityConstants.SCENE_DISCOVER;
    }

    public List<String> getValidScenes() {
        List<String> scenes = getCommunity().getValidScenes();
        if (scenes == null || scenes.isEmpty()) {
            return List.of(CommunityConstants.SCENE_DISCOVER, CommunityConstants.SCENE_FEATURED);
        }
        return scenes;
    }

    public boolean isValidScene(String scene) {
        return scene != null && getValidScenes().contains(scene);
    }

    public boolean isPinV2Enabled() {
        return getCommunity().isPinV2Enabled();
    }

    public boolean isDisableScenePolicy() {
        return getCommunity().isDisableScenePolicy();
    }

    public int getFeedRecallLimit() {
        int val = getCommunity().getFeedRecallLimit();
        return (val >= 1 && val <= MAX_FEED_RECALL_LIMIT) ? val : DEFAULT_FEED_RECALL_LIMIT;
    }

    public int getAllPostsLimit() {
        int val = getCommunity().getAllPostsLimit();
        return (val >= 1 && val <= MAX_ALL_POSTS_LIMIT) ? val : DEFAULT_ALL_POSTS_LIMIT;
    }

    public int getNoClickExposureThreshold() {
        int val = getCommunity().getNoClickExposureThreshold();
        return val > 0 ? val : DEFAULT_NO_CLICK_THRESHOLD;
    }

    public Duration getSessionIdleTtl() {
        int minutes = getCommunity().getSessionIdleTtlMinutes();
        if (minutes < 5 || minutes > 120) {
            minutes = DEFAULT_SESSION_IDLE_TTL_MINUTES;
        }
        return Duration.ofMinutes(minutes);
    }

    public Duration getEntryClickTtl() {
        int days = getCommunity().getEntryClickTtlDays();
        if (days < 7 || days > 90) {
            days = DEFAULT_ENTRY_CLICK_TTL_DAYS;
        }
        return Duration.ofDays(days);
    }

    /**
     * 将动态配置转换为精排评分权重，任何 0 值项自动回退编译期默认权重。
     */
    public ScoringWeights getScoringWeights() {
        ScoringWeights defaults = ScoringWeights.defaults();
        DynamicGatewayConfig.RankingSettings r = getCommunity().getRanking();
        if (r == null) {
            return defaults;
        }
        return new ScoringWeights(
                r.getBase() != 0 ? r.getBase() : defaults.base(),
                r.getPinBonus() != 0 ? r.getPinBonus() : defaults.pinBonus(),
                r.getRecentBonus() != 0 ? r.getRecentBonus() : defaults.recentBonus(),
                r.getNoClickPenalty() != 0 ? r.getNoClickPenalty() : defaults.noClickPenalty(),
                r.getReadPenalty() != 0 ? r.getReadPenalty() : defaults.readPenalty(),
                r.getRecentBoostCapHr() != 0 ? r.getRecentBoostCapHr() : defaults.recentBoostCapHr(),
                r.getMinValidView() != 0 ? r.getMinValidView() : defaults.minValidView(),
                r.getRecentBoostLimit() != 0.0 ? r.getRecentBoostLimit() : defaults.recentBoostLimit(),
                r.getLongTermBoostLimit() != 0.0 ? r.getLongTermBoostLimit() : defaults.longTermBoostLimit(),
                r.getLongTermBoundaryHr() != 0 ? r.getLongTermBoundaryHr() : defaults.longTermBoundaryHr(),
                r.getPinEffectiveHr() != 0 ? r.getPinEffectiveHr() : defaults.pinEffectiveHr()
        );
    }

    /**
     * 读取社区入口热配置快照。
     */
    public EntryNacosConfig getEntryConfig() {
        DynamicGatewayConfig.EntrySettings e = getCommunity().getEntry();
        if (e == null) {
            return new EntryNacosConfig(false, "", List.of(), 0L, 0L);
        }
        List<Long> whitelist = e.getSpaceWhitelistIds() != null ? List.copyOf(e.getSpaceWhitelistIds()) : List.of();
        String title = e.getTitle() != null ? e.getTitle() : "";
        return new EntryNacosConfig(
                e.isEnabled(),
                title,
                whitelist,
                e.getNewTagOnlineStartUnix(),
                e.getNewTagGlobalOfflineUnix()
        );
    }

    public boolean isAdmissionEnabled() {
        return getAdmission().isEnabled();
    }

    public int getUserSpaceCacheTtlSeconds() {
        int ttl = getAdmission().getUserSpaceCacheTtl();
        return ttl > 0 ? ttl : DEFAULT_USER_SPACE_CACHE_TTL_SECONDS;
    }

    public DynamicGatewayConfig.ChannelAdmissionPolicy getAdmissionPolicy(String scene) {
        Map<String, DynamicGatewayConfig.ChannelAdmissionPolicy> channels = getAdmission().getChannels();
        if (channels != null && scene != null && channels.containsKey(scene) && channels.get(scene) != null) {
            return channels.get(scene);
        }
        return new DynamicGatewayConfig.ChannelAdmissionPolicy();
    }

    public int getFeedPageSizeMax(String scene) {
        DynamicGatewayConfig.ChannelFeedConfig cfg = getChannelFeedConfig(scene);
        if (cfg != null && cfg.getPageSizeMax() > 0) {
            return cfg.getPageSizeMax();
        }
        return CommunityConstants.SCENE_FEATURED.equals(scene) ? DEFAULT_FEATURED_PAGE_SIZE_MAX : DEFAULT_DISCOVER_PAGE_SIZE_MAX;
    }

    public int getFeedPageSizeDefault(String scene) {
        DynamicGatewayConfig.ChannelFeedConfig cfg = getChannelFeedConfig(scene);
        int maxSize = getFeedPageSizeMax(scene);
        int def = (cfg != null && cfg.getPageSizeDefault() > 0)
                ? cfg.getPageSizeDefault()
                : (CommunityConstants.SCENE_FEATURED.equals(scene) ? DEFAULT_FEATURED_PAGE_SIZE : DEFAULT_DISCOVER_PAGE_SIZE);
        return Math.min(def, maxSize);
    }

    public int getLikeRateLimitPerMinute(String scene) {
        DynamicGatewayConfig.ChannelFeedConfig cfg = getChannelFeedConfig(scene);
        if (cfg != null && cfg.getLikeRateLimitPerMinute() > 0) {
            return cfg.getLikeRateLimitPerMinute();
        }
        return CommunityConstants.SCENE_FEATURED.equals(scene) ? DEFAULT_FEATURED_LIKE_RATE_LIMIT : DEFAULT_DISCOVER_LIKE_RATE_LIMIT;
    }

    public int getDurationLockThresholdSeconds(String scene) {
        DynamicGatewayConfig.ChannelAdmissionPolicy policy = getAdmissionPolicy(scene);
        return policy.getDailyDurationLimitSeconds() > 0
                ? policy.getDailyDurationLimitSeconds()
                : DEFAULT_DURATION_LOCK_THRESHOLD_SECONDS;
    }

    public DynamicGatewayConfig.FallbackConfig getFallback() {
        DynamicGatewayConfig.FallbackConfig cfg = getSnapshot().getFallback();
        return cfg != null ? cfg : DynamicGatewayConfig.FallbackConfig.defaults();
    }

    public DynamicGatewayConfig.UploadConfig getUpload() {
        DynamicGatewayConfig.UploadConfig cfg = getSnapshot().getUpload();
        return cfg != null ? cfg : DynamicGatewayConfig.UploadConfig.defaults();
    }

    private DynamicGatewayConfig.AdmissionConfig getAdmission() {
        DynamicGatewayConfig.AdmissionConfig cfg = getSnapshot().getAdmission();
        return cfg != null ? cfg : DynamicGatewayConfig.AdmissionConfig.defaults();
    }

    private DynamicGatewayConfig.ChannelFeedConfig getChannelFeedConfig(String scene) {
        Map<String, DynamicGatewayConfig.ChannelFeedConfig> channels = getSnapshot().getChannels();
        if (channels == null || scene == null) {
            return null;
        }
        return channels.get(scene);
    }

    static boolean matchesPrefix(Set<String> keys, String prefix) {
        if (keys == null || keys.isEmpty()) {
            return false;
        }
        String dotPrefix = prefix + ".";
        for (String key : keys) {
            if (key == null) {
                continue;
            }
            String normalized = key.trim().toLowerCase(Locale.ROOT);
            if (normalized.equals(prefix) || normalized.startsWith(dotPrefix)) {
                return true;
            }
        }
        return false;
    }

    private static Validator resolveValidator(ObjectProvider<Validator> provider) {
        Validator provided = provider != null ? provider.getIfAvailable() : null;
        return provided != null ? provided : defaultValidator();
    }

    private static Validator defaultValidator() {
        return DefaultValidatorHolder.INSTANCE;
    }

    private static String describeCause(Throwable ex) {
        Throwable root = ex;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        return ex.getMessage() + (root != ex ? " (" + root.getMessage() + ")" : "");
    }

    private static final class DefaultValidatorHolder {
        private static final ValidatorFactory FACTORY = Validation.buildDefaultValidatorFactory();
        private static final Validator INSTANCE = FACTORY.getValidator();
    }
}
