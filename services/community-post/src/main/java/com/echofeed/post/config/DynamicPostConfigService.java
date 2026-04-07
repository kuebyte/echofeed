package com.echofeed.post.config;

import com.echofeed.post.constant.PostConstants;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.bind.BindResult;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.cloud.context.environment.EnvironmentChangeEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/**
 * 动态热配置访问门面：基于 Spring Cloud Alibaba 原生 {@code spring.config.import} + {@link EnvironmentChangeEvent}
 * 监听 Nacos {@code DYNAMIC_GROUP/dcc-community-post.yaml}（前缀 {@code echofeed.dcc.post}）变更。
 * <p>
 * 每次刷新均通过 {@link Binder} 绑定为全新候选快照并执行 Jakarta {@link Validator} 预校验：
 * 校验通过后原子替换 {@link AtomicReference} 快照，任何绑定失败或校验违规均记录 ERROR 告警并完整保留上一有效快照。
 */
@Slf4j
@Component
public class DynamicPostConfigService {

    private final CommunityPostProperties staticProps;
    private final Environment environment;
    private final Validator validator;
    private final AtomicReference<DynamicPostConfig> snapshotRef = new AtomicReference<>(
            normalizeSnapshot(DynamicPostConfig.defaults(), false)
    );
    private final AtomicLong version = new AtomicLong(0L);
    private final AtomicReference<Instant> lastUpdatedAt = new AtomicReference<>();

    @Autowired
    public DynamicPostConfigService(
            CommunityPostProperties staticProps,
            Environment environment,
            ObjectProvider<Validator> validatorProvider
    ) {
        this(staticProps, environment, validatorProvider != null ? validatorProvider.getIfAvailable() : null);
    }

    /**
     * 供离线或单元测试构造本地动态配置门面（默认使用静态回落与默认快照）。
     */
    public DynamicPostConfigService(CommunityPostProperties staticProps) {
        this(staticProps, null, (Validator) null);
    }

    /**
     * 供单元测试注入自定义 {@link Environment} 构造动态配置门面。
     */
    public DynamicPostConfigService(CommunityPostProperties staticProps, Environment environment) {
        this(staticProps, environment, (Validator) null);
    }

    /**
     * 完整构造器：允许显式指定 {@link Environment} 与 Jakarta {@link Validator}。
     */
    public DynamicPostConfigService(
            CommunityPostProperties staticProps,
            Environment environment,
            Validator validator
    ) {
        this.staticProps = staticProps != null ? staticProps : new CommunityPostProperties();
        this.environment = environment;
        this.validator = validator != null ? validator : DefaultValidatorHolder.INSTANCE;
        if (this.environment != null) {
            refreshFromEnvironment(true);
        }
    }

    /**
     * 响应 Spring Cloud Nacos 配置热刷新事件：仅当变更键命中 {@code echofeed.dcc.post} 前缀时触发安全重绑。
     */
    @EventListener
    public void onEnvironmentChange(EnvironmentChangeEvent event) {
        if (event == null || !hasRelevantKey(event.getKeys())) {
            return;
        }
        refreshFromEnvironment(false);
    }

    /**
     * 从当前 {@link Environment} 重新绑定并预校验动态配置快照。
     *
     * @return 是否成功应用新快照；绑定失败、校验失败或无可用环境时返回 {@code false} 并保留上一有效快照
     */
    public boolean refreshFromEnvironment() {
        return refreshFromEnvironment(false);
    }

    private boolean refreshFromEnvironment(boolean initialLoad) {
        if (environment == null) {
            return false;
        }
        Binder binder = Binder.get(environment);
        DynamicPostConfig candidate;
        try {
            BindResult<DynamicPostConfig> bound = binder.bind(DynamicPostConfig.PREFIX, DynamicPostConfig.class);
            if (!bound.isBound()) {
                if (initialLoad) {
                    return false;
                }
                // 当运行期所有动态配置键均被清空时，安全回落至默认快照
                candidate = DynamicPostConfig.defaults();
            } else {
                candidate = bound.get();
            }
        } catch (Exception ex) {
            log.error("[dcc-post] 绑定动态配置失败（prefix={}），拒绝覆盖并保留上一有效快照: {}",
                    DynamicPostConfig.PREFIX, ex.getMessage(), ex);
            return false;
        }

        Set<ConstraintViolation<DynamicPostConfig>> violations = validator.validate(candidate);
        if (!violations.isEmpty()) {
            String details = violations.stream()
                    .map(v -> v.getPropertyPath() + ": " + v.getMessage())
                    .sorted()
                    .collect(Collectors.joining("; "));
            log.error("[dcc-post] 动态配置预校验失败（prefix={}），拒绝覆盖并保留上一有效快照: {}",
                    DynamicPostConfig.PREFIX, details);
            return false;
        }

        boolean hasNestedPinDuration = binder.bind(DynamicPostConfig.PREFIX + ".post.pin-duration", Duration.class)
                .isBound();
        DynamicPostConfig normalized = normalizeSnapshot(candidate, hasNestedPinDuration);
        snapshotRef.set(normalized);
        long newVersion = version.incrementAndGet();
        lastUpdatedAt.set(Instant.now());
        log.info("[dcc-post] 动态配置快照已原子刷新（prefix={}, version={}）", DynamicPostConfig.PREFIX, newVersion);
        return true;
    }

    /**
     * 无锁读取当前生效的动态配置快照。
     */
    public DynamicPostConfig current() {
        DynamicPostConfig snap = snapshotRef.get();
        return snap != null ? snap : DynamicPostConfig.defaults();
    }

    /**
     * 兼容既有调用方的快照读取别名，等价于 {@link #current()}。
     */
    public DynamicPostConfig snapshot() {
        return current();
    }

    /**
     * 获取当前快照成功刷新版本号（初始默认快照为 0）。
     */
    public long getVersion() {
        return version.get();
    }

    /**
     * 获取最近一次成功刷新时间戳（未刷新过时为 {@code null}）。
     */
    public Instant getLastUpdatedAt() {
        return lastUpdatedAt.get();
    }

    /**
     * 获取帖子默认置顶有效期（默认 72h）。
     */
    public Duration getPinDuration() {
        Duration pinDuration = current().getPost().getPinDuration();
        return (pinDuration != null && !pinDuration.isNegative() && !pinDuration.isZero())
                ? pinDuration
                : PostConstants.DEFAULT_PIN_DURATION;
    }

    /**
     * 获取评论审核提供方标识（local / http）。
     */
    public String getCommentAuditProvider() {
        String dyn = current().getCommentAudit().getProvider();
        if (dyn != null && !dyn.isBlank()) {
            return dyn.trim().toLowerCase(Locale.ROOT);
        }
        String stat = staticProps.getComments().getAudit().getProvider();
        return (stat != null && !stat.isBlank()) ? stat.trim().toLowerCase(Locale.ROOT) : "local";
    }

    /**
     * 获取本地审核默认放行开关。
     */
    public boolean isLocalAuditDefaultAllow() {
        Boolean dyn = current().getCommentAudit().getDefaultAllow();
        if (dyn != null) {
            return dyn;
        }
        return staticProps.getComments().getAudit().getLocal().isDefaultAllow();
    }

    /**
     * 获取本地审核动态敏感词列表（动态配置非空优先，否则回退静态配置）。
     */
    public List<String> getLocalAuditBlockedWords() {
        List<String> dyn = current().getCommentAudit().getBlockedWords();
        if (dyn != null && !dyn.isEmpty()) {
            return dyn;
        }
        List<String> stat = staticProps.getComments().getAudit().getLocal().getBlockedWords();
        return stat != null ? stat : List.of();
    }

    /**
     * 获取单用户每分钟发评上限。
     */
    public int getCreateCommentRateLimitPerMinute() {
        Integer dyn = current().getRateLimit().getCreateCommentPerUserPerMinute();
        if (dyn != null && dyn > 0) {
            return dyn;
        }
        int stat = staticProps.getComments().getRateLimit().getCreatePerUserPerMinute();
        return stat > 0 ? stat : 10;
    }

    /**
     * 获取单用户每分钟点赞评论上限。
     */
    public int getLikeCommentRateLimitPerMinute() {
        Integer dyn = current().getRateLimit().getLikeCommentPerUserPerMinute();
        if (dyn != null && dyn > 0) {
            return dyn;
        }
        int stat = staticProps.getComments().getRateLimit().getLikePerUserPerMinute();
        return stat > 0 ? stat : 120;
    }

    /**
     * 获取单用户每分钟点赞帖子上限。
     */
    public int getLikePostRateLimitPerMinute() {
        Integer dyn = current().getRateLimit().getLikePostPerUserPerMinute();
        return (dyn != null && dyn > 0) ? dyn : 60;
    }

    /**
     * 判断定时发布后台任务是否开启（静态开关与动态开关均需开启）。
     */
    public boolean isScheduledPublishEnabled() {
        if (!staticProps.getScheduledPublish().isEnabled()) {
            return false;
        }
        Boolean dyn = current().getScheduledPublish().getEnabled();
        return dyn == null || dyn;
    }

    /**
     * 获取定时发布扫描间隔。
     */
    public Duration getScheduledPublishScanInterval() {
        Duration dyn = current().getScheduledPublish().getScanInterval();
        if (dyn != null && !dyn.isNegative() && !dyn.isZero()) {
            return dyn;
        }
        Duration stat = staticProps.getScheduledPublish().getScanInterval();
        return (stat != null && !stat.isNegative() && !stat.isZero()) ? stat : Duration.ofSeconds(5);
    }

    /**
     * 获取指定场景（discover / featured）的评论动态配置。
     */
    public DynamicPostConfig.SceneCommentConfig getSceneCommentConfig(String scene) {
        String key = (scene != null && !scene.isBlank())
                ? scene.trim().toLowerCase(Locale.ROOT)
                : PostConstants.SCENE_DISCOVER;
        DynamicPostConfig.SceneCommentConfig cfg = current().getCommunityComments().getScenes().get(key);
        return cfg != null ? cfg : DynamicPostConfig.SceneCommentConfig.defaultScene();
    }

    private static boolean hasRelevantKey(Set<String> keys) {
        if (keys == null || keys.isEmpty()) {
            return false;
        }
        for (String key : keys) {
            if (key == null) {
                continue;
            }
            String normalized = key.trim().toLowerCase(Locale.ROOT);
            if (normalized.equals(DynamicPostConfig.PREFIX)
                    || normalized.startsWith(DynamicPostConfig.PREFIX + ".")
                    || normalized.startsWith(DynamicPostConfig.PREFIX + "[")) {
                return true;
            }
        }
        return false;
    }

    /**
     * 规范化并冻结已通过校验的候选快照，确保并发无锁读取线程安全且无空集合风险。
     */
    private static DynamicPostConfig normalizeSnapshot(DynamicPostConfig source, boolean hasNestedPinDuration) {
        DynamicPostConfig normalized = new DynamicPostConfig();

        DynamicPostConfig.PostSection post = new DynamicPostConfig.PostSection();
        Duration effectivePinDuration = (!hasNestedPinDuration && source.getPinDuration() != null)
                ? source.getPinDuration()
                : source.getPost().getPinDuration();
        post.setPinDuration(effectivePinDuration != null ? effectivePinDuration : PostConstants.DEFAULT_PIN_DURATION);
        normalized.setPost(post);
        normalized.setPinDuration(null);

        DynamicPostConfig.CommentAuditSection audit = new DynamicPostConfig.CommentAuditSection();
        String provider = source.getCommentAudit().getProvider();
        audit.setProvider(provider != null ? provider.trim().toLowerCase(Locale.ROOT) : "local");
        audit.setDefaultAllow(source.getCommentAudit().getDefaultAllow());
        audit.setBlockedWords(immutableCopy(source.getCommentAudit().getBlockedWords()));
        normalized.setCommentAudit(audit);

        DynamicPostConfig.RateLimitSection rateLimit = new DynamicPostConfig.RateLimitSection();
        rateLimit.setCreateCommentPerUserPerMinute(source.getRateLimit().getCreateCommentPerUserPerMinute());
        rateLimit.setLikeCommentPerUserPerMinute(source.getRateLimit().getLikeCommentPerUserPerMinute());
        rateLimit.setLikePostPerUserPerMinute(source.getRateLimit().getLikePostPerUserPerMinute());
        normalized.setRateLimit(rateLimit);

        DynamicPostConfig.ScheduledPublishSection scheduled = new DynamicPostConfig.ScheduledPublishSection();
        scheduled.setEnabled(source.getScheduledPublish().getEnabled());
        scheduled.setScanInterval(source.getScheduledPublish().getScanInterval());
        normalized.setScheduledPublish(scheduled);

        DynamicPostConfig.CommunityCommentsSection comments = new DynamicPostConfig.CommunityCommentsSection();
        Map<String, DynamicPostConfig.SceneCommentConfig> mergedScenes = new LinkedHashMap<>();
        DynamicPostConfig.CommunityCommentsSection.defaultScenes()
                .forEach((k, v) -> mergedScenes.put(k, copySceneConfig(v)));
        if (source.getCommunityComments() != null && source.getCommunityComments().getScenes() != null) {
            source.getCommunityComments().getScenes().forEach((rawKey, sceneCfg) -> {
                if (rawKey != null && !rawKey.isBlank() && sceneCfg != null) {
                    mergedScenes.put(rawKey.trim().toLowerCase(Locale.ROOT), copySceneConfig(sceneCfg));
                }
            });
        }
        comments.setScenes(Collections.unmodifiableMap(mergedScenes));
        normalized.setCommunityComments(comments);

        return normalized;
    }

    private static DynamicPostConfig.SceneCommentConfig copySceneConfig(DynamicPostConfig.SceneCommentConfig src) {
        DynamicPostConfig.SceneCommentConfig copy = new DynamicPostConfig.SceneCommentConfig();
        copy.setEnabled(src.getEnabled());
        copy.setSubmitEnabled(src.getSubmitEnabled());
        copy.setPolicyVersion(src.getPolicyVersion() != null ? src.getPolicyVersion().trim() : "v1");

        DynamicPostConfig.AnonymousIdentityPool srcPool = src.getAnonymousIdentity() != null
                ? src.getAnonymousIdentity()
                : DynamicPostConfig.AnonymousIdentityPool.defaults();
        DynamicPostConfig.AnonymousIdentityPool pool = new DynamicPostConfig.AnonymousIdentityPool();
        pool.setAtmosphereWords(immutableCopy(srcPool.getAtmosphereWords()));
        pool.setActionWords(immutableCopy(srcPool.getActionWords()));
        pool.setCelestialWords(immutableCopy(srcPool.getCelestialWords()));
        pool.setNeutralRoles(immutableCopy(srcPool.getNeutralRoles()));
        pool.setProhibitedCombinations(immutableCopy(srcPool.getProhibitedCombinations()));
        pool.setAvatarPool(immutableCopy(srcPool.getAvatarPool()));
        copy.setAnonymousIdentity(pool);
        return copy;
    }

    private static List<String> immutableCopy(List<String> list) {
        if (list == null || list.isEmpty()) {
            return List.of();
        }
        return list.stream().filter(Objects::nonNull).toList();
    }

    /**
     * 延迟初始化默认 Jakarta Validator，便于纯单元测试离线构造时保持与运行期一致的预校验语义。
     */
    private static final class DefaultValidatorHolder {
        private static final Validator INSTANCE = buildDefaultValidator();

        private static Validator buildDefaultValidator() {
            ValidatorFactory factory = Validation.buildDefaultValidatorFactory();
            return factory.getValidator();
        }
    }
}
