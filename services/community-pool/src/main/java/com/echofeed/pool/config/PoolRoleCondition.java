package com.echofeed.pool.config;

import com.echofeed.pool.config.ConditionalOnPoolRole.PoolRole;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotatedTypeMetadata;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 根据激活的 Spring Profile 与 {@code echofeed.pool.active-profile} 精确判定当前进程启用的角色集合。
 * <ul>
 *     <li>{@code all}（默认）：启用 API + EVENT_CONSUMER + REPORT_CONSUMER；</li>
 *     <li>{@code api}：仅启用 API；</li>
 *     <li>{@code event-consumer}：仅启用 EVENT_CONSUMER；</li>
 *     <li>{@code report-consumer}：仅启用 REPORT_CONSUMER。</li>
 * </ul>
 */
public class PoolRoleCondition implements Condition {

    public static final String PROFILE_ALL = "all";
    public static final String PROFILE_API = "api";
    public static final String PROFILE_EVENT_CONSUMER = "event-consumer";
    public static final String PROFILE_REPORT_CONSUMER = "report-consumer";

    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
        Map<String, Object> attrs = metadata.getAnnotationAttributes(ConditionalOnPoolRole.class.getName());
        if (attrs == null) {
            return true;
        }
        PoolRole[] required = (PoolRole[]) attrs.get("value");
        if (required == null || required.length == 0) {
            return true;
        }

        Set<PoolRole> enabledRoles = resolveEnabledRoles(context.getEnvironment());
        for (PoolRole role : required) {
            if (enabledRoles.contains(role)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 解析当前环境应启用的角色集合（显式 Spring Profile 优先于 {@code echofeed.pool.active-profile}）。
     */
    public static Set<PoolRole> resolveEnabledRoles(Environment env) {
        EnumSet<PoolRole> roles = EnumSet.noneOf(PoolRole.class);
        boolean matchedRoleProfile = false;

        if (env != null) {
            for (String rawProfile : env.getActiveProfiles()) {
                if (rawProfile == null || rawProfile.isBlank()) {
                    continue;
                }
                if (applyProfileToken(rawProfile.trim().toLowerCase(Locale.ROOT), roles)) {
                    matchedRoleProfile = true;
                }
            }
            if (!matchedRoleProfile) {
                String activeProp = env.getProperty("echofeed.pool.active-profile", PROFILE_ALL);
                if (activeProp != null && !activeProp.isBlank()) {
                    for (String token : activeProp.split(",")) {
                        if (applyProfileToken(token.trim().toLowerCase(Locale.ROOT), roles)) {
                            matchedRoleProfile = true;
                        }
                    }
                }
            }
        }

        if (!matchedRoleProfile) {
            roles.addAll(EnumSet.allOf(PoolRole.class));
        }
        return roles;
    }

    private static boolean applyProfileToken(String token, EnumSet<PoolRole> roles) {
        return switch (token) {
            case PROFILE_ALL -> {
                roles.addAll(EnumSet.allOf(PoolRole.class));
                yield true;
            }
            case PROFILE_API -> {
                roles.add(PoolRole.API);
                yield true;
            }
            case PROFILE_EVENT_CONSUMER -> {
                roles.add(PoolRole.EVENT_CONSUMER);
                yield true;
            }
            case PROFILE_REPORT_CONSUMER -> {
                roles.add(PoolRole.REPORT_CONSUMER);
                yield true;
            }
            default -> false;
        };
    }
}
