package com.echofeed.pool.config;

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

import java.time.Instant;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/**
 * 内容池动态配置管理服务：基于 Spring Cloud Alibaba 原生 {@link EnvironmentChangeEvent} 与 Spring Boot {@link Binder}
 * 安全热刷新 {@code echofeed.dcc.pool} 配置快照。
 * <p>
 * 每次刷新均先绑定为独立候选快照并执行 Jakarta {@link Validator} 预校验，校验全过才原子替换 {@link AtomicReference}；
 * 若配置类型非法或越界，记录告警并完整保留上一份有效快照，避免非法热配置破坏运行期查询与消费链路。
 */
@Slf4j
@Service
public class PoolDynamicConfigService {

    /**
     * 绑定的动态配置统一前缀。
     */
    public static final String CONFIG_PREFIX = PoolDynamicConfig.CONFIG_PREFIX;

    private final Environment environment;
    private final Validator validator;
    private final AtomicReference<PoolDynamicConfig> snapshot;
    private final AtomicLong version = new AtomicLong(0L);
    private final AtomicReference<Instant> lastUpdatedAt = new AtomicReference<>();

    @Autowired
    public PoolDynamicConfigService(
            Environment environment,
            ObjectProvider<Validator> validatorProvider
    ) {
        this(environment, resolveValidator(validatorProvider), PoolDynamicConfig.defaults(), true);
    }

    /**
     * 显式传入 {@link Environment} 与 {@link Validator} 构造（供单测与定制装配使用）。
     */
    public PoolDynamicConfigService(Environment environment, Validator validator) {
        this(environment, validator != null ? validator : defaultValidator(), PoolDynamicConfig.defaults(), true);
    }

    private PoolDynamicConfigService(
            Environment environment,
            Validator validator,
            PoolDynamicConfig initialSnapshot,
            boolean loadFromEnvironment
    ) {
        this.environment = environment;
        this.validator = validator != null ? validator : defaultValidator();
        this.snapshot = new AtomicReference<>(
                initialSnapshot != null ? initialSnapshot : PoolDynamicConfig.defaults()
        );
        if (loadFromEnvironment && this.environment != null) {
            refreshFromEnvironment(this.environment);
        }
    }

    /**
     * 基于指定 {@link Environment} 构建并执行初始绑定校验（供单元测试使用）。
     */
    public static PoolDynamicConfigService fromEnvironment(Environment environment) {
        return new PoolDynamicConfigService(environment, defaultValidator());
    }

    /**
     * 直接基于本地默认或指定快照构造（供不依赖环境的纯单元测试使用）。
     */
    public static PoolDynamicConfigService inMemory(PoolDynamicConfig initial) {
        PoolDynamicConfig effective = initial != null ? initial : PoolDynamicConfig.defaults();
        return new PoolDynamicConfigService(null, defaultValidator(), effective, false);
    }

    /**
     * 监听 Spring Cloud 原生环境变更事件，仅当变更键命中 {@code echofeed.dcc.pool} 前缀时触发预校验热刷新。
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
            log.warn("[pool-dcc] Environment 为空，跳过热刷新并保留上一有效快照 (prefix={})", CONFIG_PREFIX);
            return false;
        }
        PoolDynamicConfig candidate;
        try {
            BindResult<PoolDynamicConfig> bound = Binder.get(sourceEnvironment)
                    .bind(CONFIG_PREFIX, Bindable.of(PoolDynamicConfig.class));
            candidate = bound.orElseGet(PoolDynamicConfig::defaults);
        } catch (BindException ex) {
            log.error("[pool-dcc] 动态配置绑定失败，拒绝覆盖并保留上一有效快照 (prefix={}): {}",
                    CONFIG_PREFIX, describeCause(ex));
            return false;
        } catch (RuntimeException ex) {
            log.error("[pool-dcc] 动态配置读取异常，拒绝覆盖并保留上一有效快照 (prefix={}): {}",
                    CONFIG_PREFIX, ex.getMessage(), ex);
            return false;
        }
        return applyValidatedSnapshot(candidate, "environment");
    }

    /**
     * 校验并原子替换当前内存快照（供单测与回放场景使用；非法配置将被拒绝并保留旧快照）。
     */
    public boolean updateSnapshot(PoolDynamicConfig candidate) {
        return applyValidatedSnapshot(candidate, "snapshot");
    }

    private boolean applyValidatedSnapshot(PoolDynamicConfig candidate, String source) {
        if (candidate == null) {
            log.error("[pool-dcc] 候选动态配置快照为空，拒绝覆盖并保留上一有效快照 (source={})", source);
            return false;
        }
        Set<ConstraintViolation<PoolDynamicConfig>> violations = validator.validate(candidate);
        if (!violations.isEmpty()) {
            String details = violations.stream()
                    .map(v -> v.getPropertyPath() + " " + v.getMessage())
                    .sorted()
                    .collect(Collectors.joining("; "));
            log.error("[pool-dcc] 动态配置预校验失败，拒绝覆盖并保留上一有效快照 (prefix={}, source={}): {}",
                    CONFIG_PREFIX, source, details);
            return false;
        }
        snapshot.set(candidate);
        long newVersion = version.incrementAndGet();
        lastUpdatedAt.set(Instant.now());
        log.info("[pool-dcc] 动态配置快照已原子刷新 (prefix={}, source={}, version={}, pinDuration={}, validScenes={}, durationLockThreshold={}, noClickPenalty={}, readPenalty={})",
                CONFIG_PREFIX,
                source,
                newVersion,
                candidate.resolvePinDuration(),
                candidate.resolveValidScenes(),
                candidate.resolveDurationLockThreshold(),
                candidate.resolveRanking().getNoClickPenalty(),
                candidate.resolveRanking().getReadPenalty());
        return true;
    }

    /**
     * 无锁读取当前生效的动态配置快照。
     */
    public PoolDynamicConfig current() {
        PoolDynamicConfig cfg = snapshot.get();
        return cfg != null ? cfg : PoolDynamicConfig.defaults();
    }

    /**
     * 无锁读取当前生效的动态配置快照（兼容既有 {@code get()} 调用签名）。
     */
    public PoolDynamicConfig get() {
        return current();
    }

    public long getVersion() {
        return version.get();
    }

    public Instant getLastUpdatedAt() {
        return lastUpdatedAt.get();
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
