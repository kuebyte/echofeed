package com.echofeed.gateway.interceptor;

import io.github.kuebyte.base.security.context.UserContext;
import io.github.kuebyte.base.security.context.UserContextHolder;
import com.echofeed.gateway.config.DynamicGatewayConfig;
import com.echofeed.gateway.config.GatewayDynamicConfigService;
import com.echofeed.gateway.constant.CommunityConstants;
import com.echofeed.gateway.dao.GatewayRedisDao;
import com.echofeed.gateway.exception.GatewayAccessDeniedException;
import com.echofeed.gateway.manager.AccountManager;
import com.echofeed.gateway.metrics.GatewayMetrics;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.time.Clock;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 泛化频道准入门禁拦截器：
 * <ul>
 *     <li>当 Nacos {@code admission.enabled=false}（默认）时零开销直接透传并开放评论；</li>
 *     <li>开启后依次评估：白名单（423 whitelist_blocked）、开放时段（403 time_locked）、每日浏览时长（429 duration_exceeded）；</li>
 *     <li>严禁直接写 Servlet 响应，所有拦截均抛出 {@link GatewayAccessDeniedException} 交由全局异常处理器收口。</li>
 * </ul>
 */
@Slf4j
@Component
public class ChannelAdmissionInterceptor implements HandlerInterceptor {

    private static final String COMMENT_CREATE_PATH = "/api/v1/community/comments";
    private static final int DEFAULT_CONTROL_TIME_START = 0;
    private static final int DEFAULT_CONTROL_TIME_END = 1080;

    private final GatewayDynamicConfigService dynamicConfig;
    private final GatewayRedisDao redisDao;
    private final AccountManager accountManager;
    private final GatewayMetrics metrics;
    private final Clock clock;

    @Autowired
    public ChannelAdmissionInterceptor(
            ObjectProvider<GatewayDynamicConfigService> dynamicConfigProvider,
            ObjectProvider<GatewayRedisDao> redisDaoProvider,
            ObjectProvider<AccountManager> accountManagerProvider,
            ObjectProvider<GatewayMetrics> metricsProvider,
            ObjectProvider<Clock> clockProvider
    ) {
        this(
                dynamicConfigProvider != null ? dynamicConfigProvider.getIfAvailable() : null,
                redisDaoProvider != null ? redisDaoProvider.getIfAvailable() : null,
                accountManagerProvider != null ? accountManagerProvider.getIfAvailable() : null,
                metricsProvider != null ? metricsProvider.getIfAvailable(GatewayMetrics::noop) : GatewayMetrics.noop(),
                clockProvider != null ? clockProvider.getIfAvailable(() -> Clock.system(CommunityConstants.DEFAULT_ZONE))
                        : Clock.system(CommunityConstants.DEFAULT_ZONE)
        );
    }

    public ChannelAdmissionInterceptor(
            GatewayDynamicConfigService dynamicConfig,
            GatewayRedisDao redisDao,
            AccountManager accountManager,
            GatewayMetrics metrics,
            Clock clock
    ) {
        this.dynamicConfig = dynamicConfig;
        this.redisDao = redisDao;
        this.accountManager = accountManager;
        this.metrics = metrics != null ? metrics : GatewayMetrics.noop();
        this.clock = clock != null ? clock : Clock.system(CommunityConstants.DEFAULT_ZONE);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod hm)) {
            return true;
        }
        GatewayAccess access = GatewayAuthInterceptor.resolveAccessAnnotation(hm);
        if (access == null || !access.admission()) {
            return true;
        }

        // 全局准入总开关关闭（默认）时直接透传，并默认开放评论功能
        if (dynamicConfig == null || !dynamicConfig.isAdmissionEnabled()) {
            GatewayChannelContext.set(0, false, true);
            return true;
        }

        String scene = resolveRequestScene(request);
        DynamicGatewayConfig.ChannelAdmissionPolicy rule = dynamicConfig.getAdmissionPolicy(scene);

        UserContext userContext = UserContextHolder.get();
        long uid = (userContext != null && userContext.getUserId() != null) ? userContext.getUserId() : 0L;
        long spaceId = (userContext != null && userContext.getSpaceId() != null) ? userContext.getSpaceId() : 0L;
        List<Long> spaceIds = resolveUserSpaces(uid, spaceId);

        boolean controlExempt = isControlExempt(spaceId, spaceIds, rule.getExemptSpaceIds());
        GatewayChannelContext.set(rule.getDailyDurationLimitSeconds(), controlExempt, rule.effectiveCommentsEnabled());
        long nowSec = Instant.now(clock).getEpochSecond();

        // 1. 白名单门禁 -> 423 whitelist_blocked
        if (rule.isWhitelistEnabled() && !matchesSpaceSet(rule.getSpaceWhitelistIds(), spaceId, spaceIds)) {
            log.info("频道白名单门禁拦截 uid={} space_id={} scene={}", uid, spaceId, scene);
            metrics.recordChannelAdmission("whitelist_blocked");
            throw GatewayAccessDeniedException.whitelistBlocked("当前空间暂未开放该频道", nowSec);
        }

        // 发表评论仅校验白名单与评论开关，不受浏览开放时段与每日时长限制
        boolean isCommentCreate = "POST".equalsIgnoreCase(request.getMethod())
                && COMMENT_CREATE_PATH.equals(request.getRequestURI());

        if (!isCommentCreate && !controlExempt) {
            // 2. 开放时段门禁 -> 403 time_locked
            if (rule.isTimeRangeEnabled()) {
                int startMin = rule.getControlTimeStart();
                int endMin = rule.getControlTimeEnd();
                if (startMin < 0 || startMin > 1439) {
                    startMin = DEFAULT_CONTROL_TIME_START;
                }
                if (endMin <= 0 || endMin > 1440) {
                    endMin = DEFAULT_CONTROL_TIME_END;
                }
                ZonedDateTime nowZdt = ZonedDateTime.now(clock).withZoneSameInstant(CommunityConstants.DEFAULT_ZONE);
                int curMin = nowZdt.getHour() * 60 + nowZdt.getMinute();
                if (curMin >= startMin && curMin <= endMin) {
                    String endTime = String.format("%d:%02d", endMin / 60, endMin % 60);
                    String msg = "当前时段暂未开放浏览";
                    String subMsg = String.format("频道将在 %s 后开放", endTime);
                    log.info("频道时段门禁拦截 uid={} space_id={} scene={} next_open_at={}", uid, spaceId, scene, endTime);
                    metrics.recordChannelAdmission("time_locked");
                    throw GatewayAccessDeniedException.timeLocked(msg, subMsg, endTime, nowSec);
                }
            }

            // 3. 每日浏览时长门禁 -> 429 duration_exceeded（读取异常 fail-open 避免误伤正常用户）
            if (rule.isDailyDurationLimitEnabled() && rule.getDailyDurationLimitSeconds() > 0 && uid > 0L && redisDao != null) {
                int thresholdSeconds = rule.getDailyDurationLimitSeconds();
                int accumulated = 0;
                try {
                    accumulated = redisDao.getUserBrowseDurationForScene(scene, uid);
                } catch (Exception ex) {
                    log.warn("读取用户浏览时长失败（fail-open 放行）uid={} scene={} err={}", uid, scene, ex.getMessage());
                }
                if (accumulated >= thresholdSeconds) {
                    int thresholdMinutes = thresholdSeconds / 60;
                    long lastUpdatedAt = 0L;
                    try {
                        lastUpdatedAt = redisDao.getUserBrowseDurationUpdatedAtForScene(scene, uid);
                    } catch (Exception ignored) {
                        // 忽略最后更新时间查询失败
                    }
                    String msg = "今日浏览时长已达上限";
                    String subMsg = String.format("每天 %d 分钟的浏览时间刚好合适，明天再来看看吧！", thresholdMinutes);
                    log.info("频道每日时长门禁拦截 uid={} space_id={} scene={} accumulated={}s threshold={}s",
                            uid, spaceId, scene, accumulated, thresholdSeconds);
                    metrics.recordChannelAdmission("duration_exceeded");
                    throw GatewayAccessDeniedException.durationExceeded(
                            msg, subMsg, thresholdMinutes, accumulated, thresholdSeconds, lastUpdatedAt, nowSec);
                }
            }
        }

        metrics.recordChannelAdmission("pass");
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        GatewayChannelContext.clear();
    }

    private String resolveRequestScene(HttpServletRequest request) {
        String scene = request.getParameter("scene");
        return (scene != null && !scene.isBlank()) ? scene.trim() : CommunityConstants.SCENE_DISCOVER;
    }

    private List<Long> resolveUserSpaces(long uid, long headerSpaceId) {
        List<Long> ids = new ArrayList<>();
        if (headerSpaceId > 0L) {
            ids.add(headerSpaceId);
        }
        if (uid > 0L && accountManager != null) {
            for (Long id : accountManager.getUserSpaceIds(uid)) {
                if (id != null && id > 0L && !ids.contains(id)) {
                    ids.add(id);
                }
            }
        }
        return ids;
    }

    private static boolean isControlExempt(long spaceId, List<Long> spaceIds, List<Long> exemptIds) {
        if (exemptIds == null || exemptIds.isEmpty()) {
            return false;
        }
        if (spaceId > 0L && exemptIds.contains(spaceId)) {
            return true;
        }
        for (Long id : spaceIds) {
            if (id != null && exemptIds.contains(id)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesSpaceSet(List<Long> allowed, long primaryId, List<Long> allIds) {
        if (allowed == null || allowed.isEmpty()) {
            return false;
        }
        if (primaryId > 0L && allowed.contains(primaryId)) {
            return true;
        }
        for (Long id : allIds) {
            if (id != null && id > 0L && allowed.contains(id)) {
                return true;
            }
        }
        return false;
    }
}
