package com.echofeed.gateway.service;

import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.security.context.UserContext;
import com.echofeed.gateway.config.GatewayDynamicConfigService;
import com.echofeed.gateway.constant.CommunityConstants;
import com.echofeed.gateway.dao.GatewayRedisDao;
import com.echofeed.gateway.enums.GatewayErrorCode;
import com.echofeed.gateway.interceptor.GatewayChannelContext;
import com.echofeed.gateway.vo.BrowseDurationVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 频道当日累计浏览时长查询服务（下沉自原 {@code FeedController} 的越层 Redis 访问逻辑）。
 */
@Service
@RequiredArgsConstructor
public class BrowseDurationService {

    private final GatewayRedisDao redisDao;
    private final GatewayDynamicConfigService dynamicConfig;

    /**
     * 查询指定用户在目标频道的当日累计浏览时长、阈值与放行态。
     */
    public BrowseDurationVO getBrowseDuration(String rawScene, UserContext user) {
        long uid = (user != null && user.isAuthenticated() && user.getUserId() != null) ? user.getUserId() : 0L;
        if (uid <= 0L) {
            throw new BusinessException(GatewayErrorCode.UNAUTHORIZED, "未授权", "unauthorized");
        }
        String scene = (rawScene != null && !rawScene.isBlank())
                ? rawScene.trim() : CommunityConstants.SCENE_FEATURED;

        int accumulatedSeconds = redisDao.getUserBrowseDurationForScene(scene, uid);
        long lastUpdatedAt = 0L;
        try {
            lastUpdatedAt = redisDao.getUserBrowseDurationUpdatedAtForScene(scene, uid);
        } catch (Exception ignored) {
            // 忽略更新时间查询异常
        }

        int threshold = dynamicConfig.getDurationLockThresholdSeconds(scene);
        int selected = GatewayChannelContext.getDurationLockThresholdSeconds();
        if (selected > 0) {
            threshold = selected;
        }
        boolean allowed = !dynamicConfig.isAdmissionEnabled()
                || GatewayChannelContext.isControlExempt()
                || accumulatedSeconds < threshold;

        return new BrowseDurationVO(scene, accumulatedSeconds, threshold, allowed, lastUpdatedAt);
    }
}
