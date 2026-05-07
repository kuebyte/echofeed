package com.echofeed.gateway.service;

import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.security.context.UserContext;
import com.echofeed.gateway.config.GatewayDynamicConfigService;
import com.echofeed.gateway.constant.CommunityConstants;
import com.echofeed.gateway.dto.ToggleLikePathReqDTO;
import com.echofeed.gateway.dto.ToggleLikeReqDTO;
import com.echofeed.gateway.enums.GatewayErrorCode;
import com.echofeed.gateway.manager.FeedCardAssembler;
import com.echofeed.gateway.manager.LikeRateLimitManager;
import com.echofeed.gateway.manager.PostDownstreamManager;
import com.echofeed.gateway.metrics.GatewayMetrics;
import com.echofeed.gateway.vo.LikeToggleVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 帖子点赞与取消点赞业务服务（下沉自原 {@code LikeController}，统一收口参数校验、限流与精选格式化逻辑）。
 */
@Slf4j
@Service
public class LikeService {

    private final PostDownstreamManager postManager;
    private final PostService postService;
    private final GatewayDynamicConfigService dynamicConfig;
    private final LikeRateLimitManager likeRateLimitManager;
    private final GatewayMetrics metrics;

    @Autowired
    public LikeService(
            PostDownstreamManager postManager,
            PostService postService,
            GatewayDynamicConfigService dynamicConfig,
            LikeRateLimitManager likeRateLimitManager,
            ObjectProvider<GatewayMetrics> metricsProvider
    ) {
        this(
                postManager,
                postService,
                dynamicConfig,
                likeRateLimitManager,
                metricsProvider != null ? metricsProvider.getIfAvailable(GatewayMetrics::noop) : GatewayMetrics.noop()
        );
    }

    public LikeService(
            PostDownstreamManager postManager,
            PostService postService,
            GatewayDynamicConfigService dynamicConfig,
            LikeRateLimitManager likeRateLimitManager,
            GatewayMetrics metrics
    ) {
        this.postManager = postManager;
        this.postService = postService;
        this.dynamicConfig = dynamicConfig;
        this.likeRateLimitManager = likeRateLimitManager;
        this.metrics = metrics != null ? metrics : GatewayMetrics.noop();
    }

    /**
     * 主契约入口：处理 {@code POST /api/v1/community/posts/like}。
     */
    public LikeToggleVO<?> toggle(String queryScene, ToggleLikeReqDTO req, UserContext user) {
        if (req == null) {
            throw new BusinessException(GatewayErrorCode.INVALID_PARAMS, "参数错误：请求体格式非法", "invalid_params");
        }
        return doToggle(queryScene, req.getPostId(), req.getAction(), req.getUserId(), req.getScene(), user);
    }

    /**
     * 兼容路径别名入口：处理 {@code POST /api/v1/community/posts/{id}/like}（缺省 post_id 注入路径 ID，缺省 action 默认 like）。
     */
    public LikeToggleVO<?> toggleByPath(
            String rawPathId,
            String queryScene,
            ToggleLikePathReqDTO req,
            UserContext user
    ) {
        Long postId = req != null ? req.getPostId() : null;
        if (postId == null) {
            postId = parsePositiveId(rawPathId);
            if (postId == null) {
                throw new BusinessException(GatewayErrorCode.INVALID_PARAMS, "参数错误：post_id 非法", "invalid_params");
            }
        }
        String action = (req != null && req.getAction() != null && !req.getAction().isBlank())
                ? req.getAction() : CommunityConstants.LIKE_ACTION_LIKE;
        Long reqUserId = req != null ? req.getUserId() : null;
        String bodyScene = req != null ? req.getScene() : null;
        return doToggle(queryScene, postId, action, reqUserId, bodyScene, user);
    }

    private LikeToggleVO<?> doToggle(
            String queryScene,
            Long postIdObj,
            String rawAction,
            Long reqUserIdObj,
            String bodyScene,
            UserContext user
    ) {
        long uid = (user != null && user.isAuthenticated() && user.getUserId() != null) ? user.getUserId() : 0L;
        if (uid <= 0L) {
            throw new BusinessException(GatewayErrorCode.UNAUTHORIZED, "未授权", "unauthorized");
        }

        long postId = postIdObj != null ? postIdObj : 0L;
        if (postId <= 0L) {
            String msg = postId < 0L ? "参数错误：post_id 非法" : "参数错误：post_id 必填";
            throw new BusinessException(GatewayErrorCode.INVALID_PARAMS, msg, "invalid_params");
        }
        String action = rawAction != null ? rawAction : "";
        if (!CommunityConstants.LIKE_ACTION_LIKE.equals(action) && !CommunityConstants.LIKE_ACTION_UNLIKE.equals(action)) {
            String msg = action.isEmpty() ? "参数错误：action 必填" : "参数错误：action 仅支持 like 或 unlike";
            throw new BusinessException(GatewayErrorCode.INVALID_PARAMS, msg, "invalid_params");
        }
        long reqUserId = reqUserIdObj != null ? reqUserIdObj : 0L;
        if (reqUserId < 0L || (reqUserId > 0L && reqUserId != uid)) {
            throw new BusinessException(GatewayErrorCode.INVALID_PARAMS,
                    "参数错误：user_id 与登录用户不一致", "invalid_params");
        }

        String scene = resolveScene(queryScene, bodyScene);
        if (CommunityConstants.SCENE_FEATURED.equals(scene)) {
            return handleFeaturedLike(uid, postId, action);
        }

        PostDownstreamManager.ToggleLikeOutcome result = postManager.toggleLike(uid, postId, action);
        int status = result.postOffline() ? CommunityConstants.FEED_CARD_STATUS_OFFLINE : result.status();
        return new LikeToggleVO<>(
                result.success(),
                result.isLiked(),
                result.changed(),
                result.displayLikeCount(),
                status
        );
    }

    private LikeToggleVO<String> handleFeaturedLike(long uid, long postId, String action) {
        int limit = dynamicConfig != null
                ? dynamicConfig.getLikeRateLimitPerMinute(CommunityConstants.SCENE_FEATURED)
                : 30;
        if (!likeRateLimitManager.allow(uid, limit)) {
            metrics.recordLikeRateLimit();
            throw new BusinessException(GatewayErrorCode.TOO_MANY_LIKES);
        }

        try {
            int postStatus = postService.getPostStatus(postId, CommunityConstants.COMMUNITY_TYPE_FEATURED, uid);
            if (postStatus != 1) {
                throw new BusinessException(GatewayErrorCode.POST_REMOVED);
            }
        } catch (BusinessException ex) {
            if (ex.getErrorCode() == GatewayErrorCode.POST_REMOVED) {
                throw ex;
            }
            log.debug("featured 点赞状态检查异常（放行继续调用 toggleLike）post_id={} err={}", postId, ex.getMessage());
        } catch (Exception ex) {
            log.debug("featured 点赞状态检查异常（放行继续调用 toggleLike）post_id={} err={}", postId, ex.getMessage());
        }

        PostDownstreamManager.ToggleLikeOutcome result = postManager.toggleLike(uid, postId, action);
        if (result.postOffline()) {
            throw new BusinessException(GatewayErrorCode.POST_REMOVED);
        }
        return new LikeToggleVO<>(
                result.success(),
                result.isLiked(),
                result.changed(),
                FeedCardAssembler.formatLikeCount(result.displayLikeCount()),
                result.status()
        );
    }

    private static String resolveScene(String queryScene, String bodyScene) {
        if (queryScene != null && !queryScene.isBlank()) {
            return queryScene.trim();
        }
        if (bodyScene != null && !bodyScene.isBlank()) {
            return bodyScene.trim();
        }
        return "";
    }

    private static Long parsePositiveId(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            long id = Long.parseLong(raw.trim());
            return id > 0L ? id : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
