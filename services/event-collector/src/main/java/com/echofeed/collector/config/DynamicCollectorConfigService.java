package com.echofeed.collector.config;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.bind.BindResult;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.cloud.context.environment.EnvironmentChangeEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.core.env.Environment;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;

/**
 * event-collector 原生 Nacos 动态配置快照服务：
 * <ul>
 *     <li>基于 Spring Cloud Alibaba {@code spring.config.import}（{@code refreshEnabled=true}）导入的
 *         {@code DYNAMIC_GROUP/dcc-event-collector.yaml}；</li>
 *     <li>监听标准 {@link EnvironmentChangeEvent}，通过 {@link Binder} 从前缀 {@value #CONFIG_PREFIX}
 *         松散绑定为候选快照对象，并执行 Jakarta {@link Validator} 与领域规则双重预校验；</li>
 *     <li>仅当绑定与预校验全部通过时才原子更新 {@link AtomicReference} 快照；非法配置记录 {@code ERROR} 告警并完整保留上一有效快照。</li>
 * </ul>
 */
@Slf4j
@Service
public class DynamicCollectorConfigService implements ApplicationListener<EnvironmentChangeEvent> {

    /**
     * 锁定的动态配置前缀（与 Nacos {@code DYNAMIC_GROUP/dcc-event-collector.yaml} 保持一致）。
     */
    public static final String CONFIG_PREFIX = "echofeed.dcc.collector";

    private final Environment environment;
    private final EventCollectorProperties staticProperties;
    private final Validator validator;

    private final AtomicReference<DynamicCollectorConfig> snapshot;
    private final AtomicLong version = new AtomicLong(0L);
    private final AtomicReference<Instant> lastUpdatedAt = new AtomicReference<>();
    private final ReentrantLock refreshLock = new ReentrantLock();

    public DynamicCollectorConfigService(
            Environment environment,
            EventCollectorProperties staticProperties,
            @Nullable Validator validator
    ) {
        this.environment = environment;
        this.staticProperties = staticProperties != null ? staticProperties : new EventCollectorProperties();
        this.validator = validator != null ? validator : DefaultValidatorHolder.INSTANCE;
        this.snapshot = new AtomicReference<>(DynamicCollectorConfig.defaultConfig(this.staticProperties));
        if (this.environment != null) {
            refreshInternal("startup");
        }
    }

    /**
     * 构造仅包含内置默认快照的服务实例（适用于离线单测或静态回退场景）。
     */
    public static DynamicCollectorConfigService withDefaults(EventCollectorProperties staticProperties) {
        return new DynamicCollectorConfigService(new StandardEnvironment(), staticProperties, null);
    }

    /**
     * 监听 Spring Cloud 环境变更事件：仅当变更键命中 {@value #CONFIG_PREFIX} 前缀时触发安全重绑。
     */
    @Override
    public void onApplicationEvent(EnvironmentChangeEvent event) {
        if (event == null || !isRelevantChange(event.getKeys())) {
            return;
        }
        refreshInternal("environment-change");
    }

    /**
     * 主动从当前 {@link Environment} 重新绑定并预校验动态配置。
     *
     * @return {@code true} 表示新快照校验通过并已原子生效；{@code false} 表示绑定或校验失败，已保留上一有效快照
     */
    public boolean refresh() {
        return refreshInternal("manual");
    }

    /**
     * 无锁读取当前生效的合法动态配置快照。
     */
    public DynamicCollectorConfig current() {
        DynamicCollectorConfig cfg = snapshot.get();
        return cfg != null ? cfg : DynamicCollectorConfig.defaultConfig(staticProperties);
    }

    /**
     * 兼容读取别名，等价于 {@link #current()}。
     */
    public DynamicCollectorConfig get() {
        return current();
    }

    /**
     * 返回带静态配置回退的当前生效路由快照。
     */
    public DynamicCollectorConfig.EffectiveRouting effectiveRouting() {
        return current().effectiveRouting(staticProperties);
    }

    /**
     * 返回带静态配置回退的当前生效频控快照。
     */
    public DynamicCollectorConfig.EffectiveFrequencyGuard effectiveFrequencyGuard() {
        return current().effectiveFrequencyGuard(staticProperties);
    }

    /**
     * 返回当前生效的非法 Token 拒绝策略（动态配置优先，缺省回退静态配置）。
     */
    public boolean effectiveRejectInvalidToken() {
        boolean staticDefault = staticProperties.getAuth().isRejectInvalidToken();
        return current().effectiveRejectInvalidToken(staticDefault);
    }

    /**
     * 返回已成功应用动态快照的递增版本号。
     */
    public long getVersion() {
        return version.get();
    }

    /**
     * 返回最近一次成功刷新快照的时间戳（未刷新过时为 {@code null}）。
     */
    public Instant getLastUpdatedAt() {
        return lastUpdatedAt.get();
    }

    private boolean refreshInternal(String trigger) {
        if (environment == null) {
            return false;
        }
        refreshLock.lock();
        try {
            DynamicCollectorConfig candidate;
            try {
                BindResult<DynamicCollectorConfig> bindResult = Binder.get(environment)
                        .bind(CONFIG_PREFIX, Bindable.of(DynamicCollectorConfig.class));
                if (!bindResult.isBound()) {
                    if ("startup".equals(trigger)) {
                        log.info("[event-collector] 未检出 {} 动态配置，保持内置默认快照", CONFIG_PREFIX);
                        return false;
                    }
                    // 动态配置键被完整移除时安全回退内置默认快照
                    candidate = DynamicCollectorConfig.defaultConfig(staticProperties);
                } else {
                    candidate = bindResult.get();
                }
            } catch (Exception ex) {
                log.error("[event-collector] 动态配置绑定失败，拒绝覆盖并保留上一有效快照 (prefix={}, trigger={}): {}",
                        CONFIG_PREFIX, trigger, rootCauseMessage(ex));
                return false;
            }

            if (candidate == null) {
                log.error("[event-collector] 动态配置绑定结果为空，拒绝覆盖并保留上一有效快照 (prefix={}, trigger={})",
                        CONFIG_PREFIX, trigger);
                return false;
            }
            candidate.ensureSectionsInitialized();

            String validationError = validateCandidate(candidate);
            if (validationError != null) {
                log.error("[event-collector] 动态配置预校验失败，拒绝覆盖并保留上一有效快照 (prefix={}, trigger={}): {}",
                        CONFIG_PREFIX, trigger, validationError);
                return false;
            }

            snapshot.set(candidate);
            long newVersion = version.incrementAndGet();
            lastUpdatedAt.set(Instant.now());

            DynamicCollectorConfig.EffectiveRouting routing = candidate.effectiveRouting(staticProperties);
            DynamicCollectorConfig.EffectiveFrequencyGuard guard = candidate.effectiveFrequencyGuard(staticProperties);
            log.info("[event-collector] 动态配置快照已刷新 (prefix={}, trigger={}, version={}, scenes={}, enforce={}, maxUid={}, maxDevice={})",
                    CONFIG_PREFIX, trigger, newVersion,
                    routing.communityScenes(), guard.enforce(),
                    guard.maxEventsPerMinute(), guard.maxDeviceEventsPerMinute());
            return true;
        } finally {
            refreshLock.unlock();
        }
    }

    private String validateCandidate(DynamicCollectorConfig candidate) {
        if (validator != null) {
            Set<ConstraintViolation<DynamicCollectorConfig>> violations = validator.validate(candidate);
            if (violations != null && !violations.isEmpty()) {
                return violations.stream()
                        .map(v -> v.getPropertyPath() + ": " + v.getMessage())
                        .sorted()
                        .collect(Collectors.joining("; "));
            }
        }
        try {
            candidate.validate();
            return null;
        } catch (IllegalArgumentException ex) {
            return ex.getMessage();
        }
    }

    private static boolean isRelevantChange(Set<String> changedKeys) {
        if (changedKeys == null || changedKeys.isEmpty()) {
            return false;
        }
        for (String key : changedKeys) {
            if (key == null || key.isBlank()) {
                continue;
            }
            String normalized = key.trim().toLowerCase(Locale.ROOT).replace('_', '-');
            if (normalized.equals(CONFIG_PREFIX)
                    || normalized.startsWith(CONFIG_PREFIX + ".")
                    || normalized.startsWith(CONFIG_PREFIX + "[")) {
                return true;
            }
        }
        return false;
    }

    private static String rootCauseMessage(Throwable throwable) {
        Throwable cursor = throwable;
        while (cursor.getCause() != null && cursor.getCause() != cursor) {
            cursor = cursor.getCause();
        }
        return cursor.getMessage() != null ? cursor.getMessage() : cursor.getClass().getSimpleName();
    }

    /**
     * 离线单测兜底默认 Jakarta Validator 延迟持有器（Spring 容器运行时优先使用注入的校验器）。
     */
    private static final class DefaultValidatorHolder {
        private static final Validator INSTANCE = createDefaultValidator();

        private static Validator createDefaultValidator() {
            try {
                ValidatorFactory factory = Validation.buildDefaultValidatorFactory();
                return factory.getValidator();
            } catch (Exception ex) {
                return null;
            }
        }
    }
}
