package com.echofeed.gateway.service;

import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.security.context.UserContext;
import com.echofeed.gateway.config.GatewayDynamicConfigService;
import com.echofeed.gateway.constant.CommunityConstants;
import com.echofeed.gateway.dao.GatewayRedisDao;
import com.echofeed.gateway.enums.GatewayErrorCode;
import com.echofeed.gateway.manager.FeedCardAssembler;
import com.echofeed.gateway.model.EntryNacosConfig;
import com.echofeed.gateway.vo.EntryVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;

/**
 * 社区入口配置聚合与点击态上报服务。
 */
@Slf4j
@Service
public class EntryService {

    private final GatewayRedisDao redisDao;
    private final GatewayDynamicConfigService dynamicConfig;
    private final Clock clock;

    @Autowired
    public EntryService(
            ObjectProvider<GatewayRedisDao> redisDaoProvider,
            GatewayDynamicConfigService dynamicConfig,
            ObjectProvider<Clock> clockProvider
    ) {
        this(
                redisDaoProvider != null ? redisDaoProvider.getIfAvailable() : null,
                dynamicConfig,
                clockProvider != null ? clockProvider.getIfAvailable(() -> Clock.system(CommunityConstants.DEFAULT_ZONE))
                        : Clock.system(CommunityConstants.DEFAULT_ZONE)
        );
    }

    public EntryService(GatewayRedisDao redisDao, GatewayDynamicConfigService dynamicConfig, Clock clock) {
        this.redisDao = redisDao;
        this.dynamicConfig = dynamicConfig;
        this.clock = clock != null ? clock : Clock.system(CommunityConstants.DEFAULT_ZONE);
    }

    /**
     * 基于当前访问者上下文计算社区入口与 New 角标展示状态。
     */
    public EntryVO getEntry(UserContext viewer) {
        if (viewer == null) {
            throw new BusinessException(GatewayErrorCode.UNAUTHORIZED, "未授权", "unauthorized");
        }
        long uid = (viewer.isAuthenticated() && viewer.getUserId() != null) ? viewer.getUserId() : 0L;
        long spaceId = viewer.getSpaceId() != null ? viewer.getSpaceId() : 0L;
        return getEntry(uid, spaceId);
    }

    /**
     * 聚合热配置与用户点击历史计算入口与 New 红点状态；游客（uid<=0）跳过点击查询。
     */
    public EntryVO getEntry(long uid, long spaceId) {
        EntryNacosConfig cfg = dynamicConfig.getEntryConfig();
        long clickedAt = 0L;
        if (uid > 0L && redisDao != null) {
            try {
                clickedAt = redisDao.getCommunityClicked(uid, CommunityConstants.ENTRY_MENU);
            } catch (Exception ex) {
                log.warn("读取入口点击记录失败（降级为未点击）uid={} err={}", uid, ex.getMessage());
                clickedAt = 0L;
            }
        }
        return FeedCardAssembler.computeEntryState(cfg, Instant.now(clock).getEpochSecond(), clickedAt, spaceId);
    }

    /**
     * 上报登录用户的社区入口点击态（Redis 不可用时降级放行，避免影响前端体验）。
     */
    public void recordEntryClick(UserContext user) {
        if (user == null || !user.isAuthenticated() || user.getUserId() == null || user.getUserId() <= 0L) {
            throw new BusinessException(GatewayErrorCode.UNAUTHORIZED, "未授权", "unauthorized");
        }
        recordEntryClick(user.getUserId());
    }

    public void recordEntryClick(long uid) {
        if (redisDao == null || uid <= 0L) {
            return;
        }
        try {
            redisDao.recordCommunityClick(uid, CommunityConstants.ENTRY_MENU, dynamicConfig.getEntryClickTtl());
        } catch (BusinessException ex) {
            if (ex.getErrorCode() == GatewayErrorCode.REDIS_UNAVAILABLE
                    || "redis_unavailable".equals(ex.getReason())) {
                log.warn("写入社区入口点击态降级 uid={} err={}", uid, ex.getMessage());
                return;
            }
            throw ex;
        }
    }
}
