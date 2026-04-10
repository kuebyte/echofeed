package com.echofeed.post.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import io.github.kuebyte.base.core.exception.BusinessException;
import com.echofeed.post.config.DynamicPostConfigService;
import com.echofeed.post.constant.PostConstants;
import com.echofeed.post.dto.post.PostPinReqDTO;
import com.echofeed.post.dto.post.PostUnpinReqDTO;
import com.echofeed.post.entity.PostEntity;
import com.echofeed.post.entity.PostScenePinEntity;
import com.echofeed.post.enums.PostErrorCode;
import com.echofeed.post.enums.PostStatus;
import com.echofeed.post.manager.PostCacheManager;
import com.echofeed.post.manager.PostTransactionHelper;
import com.echofeed.post.mapper.PostMapper;
import com.echofeed.post.mapper.PostScenePinMapper;
import com.echofeed.post.mq.PostChangeEvent;
import com.echofeed.post.mq.PostEventPublisher;
import com.echofeed.post.vo.post.ActiveScenePinVO;
import com.echofeed.post.vo.post.PinResultVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 帖子置顶管理服务（多场景独立置顶 {@code tbl_post_scene_pins} 与全局置顶 2 条上限淘汰机制）：
 * <ul>
 *     <li>单场景取消置顶时校验其余场景是否仍存在生效置顶，若仍有则保留主表 {@code is_pinned=true} 并同步过期时间；</li>
 *     <li>缓存淘汰与 Kafka 事件推送统一在 {@code afterCommit} 阶段执行。</li>
 * </ul>
 */
@Service
public class PostPinService {

    private final PostMapper postMapper;
    private final PostScenePinMapper scenePinMapper;
    private final PostCacheManager postCacheManager;
    private final PostEventPublisher eventPublisher;
    private final DynamicPostConfigService dynamicConfigService;
    private final PostTransactionHelper txHelper;

    @Autowired
    public PostPinService(
            PostMapper postMapper,
            PostScenePinMapper scenePinMapper,
            PostCacheManager postCacheManager,
            PostEventPublisher eventPublisher,
            DynamicPostConfigService dynamicConfigService,
            PostTransactionHelper txHelper
    ) {
        this.postMapper = postMapper;
        this.scenePinMapper = scenePinMapper;
        this.postCacheManager = postCacheManager;
        this.eventPublisher = eventPublisher;
        this.dynamicConfigService = dynamicConfigService;
        this.txHelper = txHelper;
    }

    /**
     * 供单元测试简化构造。
     */
    public PostPinService(
            PostMapper postMapper,
            PostScenePinMapper scenePinMapper,
            PostCacheManager postCacheManager,
            PostEventPublisher eventPublisher,
            DynamicPostConfigService dynamicConfigService
    ) {
        this(postMapper, scenePinMapper, postCacheManager, eventPublisher, dynamicConfigService, PostTransactionHelper.noOp());
    }

    /**
     * 置顶帖子（指定 {@code scene} 时写场景置顶表，未指定时按全局 2 条上限自动淘汰最早置顶帖）。
     */
    public PinResultVO pinPost(PostPinReqDTO req, long operatorId) {
        if (req == null || req.getId() == null || req.getId() <= 0L) {
            throw new BusinessException(PostErrorCode.PARAM_INVALID, "帖子 ID 必须为正整数");
        }
        return txHelper.execute(() -> {
            PostEntity post = requireAlivePost(req.getId());
            if (post.getStatus() == null || post.getStatus() != PostStatus.PUBLISHED.getCode()) {
                throw new BusinessException(PostErrorCode.POST_CANNOT_PIN);
            }
            long now = Instant.now().getEpochSecond();
            Duration defaultPinDuration = dynamicConfigService.getPinDuration();
            long expireAt = (req.getExpireAt() != null && req.getExpireAt() > now)
                    ? req.getExpireAt()
                    : now + defaultPinDuration.toSeconds();
            String scene = PostDomainRules.normalizeScene(req.getScene());

            if (!scene.isEmpty()) {
                short pinType = PostDomainRules.parsePinType(req.getPinType());
                PostScenePinEntity existingPin = scenePinMapper.findActiveBySceneAndPost(scene, post.getId(), now);
                if (existingPin != null
                        && (!Objects.equals(existingPin.getPinType(), pinType)
                        || !Objects.equals(existingPin.getExpireAt(), expireAt))) {
                    throw new BusinessException(PostErrorCode.SCENE_PIN_CONFLICT);
                }
                PostScenePinEntity entity = new PostScenePinEntity();
                entity.setScene(scene);
                entity.setPostRecordId(post.getId());
                entity.setPinType(pinType);
                entity.setPinnedAt(now);
                entity.setExpireAt(expireAt);
                entity.setOperatorId(operatorId);
                entity.setCreatedAt(now);
                entity.setUpdatedAt(now);
                scenePinMapper.upsertPin(entity);

                syncPostPinState(post, true, now, expireAt, operatorId, now);
                PostChangeEvent pinEvent = eventPublisher.buildEvent(
                        PostConstants.POST_EVENT_PIN, post, null, operatorId, "", null, null);
                long postId = post.getId();
                txHelper.afterCommit(() -> {
                    postCacheManager.evictPostDetail(postId);
                    eventPublisher.publishWithOutboxFallback(pinEvent);
                });
                return new PinResultVO(true, null);
            }

            // 传统全局置顶：最多同时 2 条置顶，超出自动挤出最早置顶帖
            List<PostEntity> activePinned = postMapper.lockActivePinnedPosts(now);
            Long evictedPostId = null;
            PostChangeEvent unpinOldestEvent = null;
            boolean alreadyPinned = activePinned != null
                    && activePinned.stream().anyMatch(p -> Objects.equals(p.getId(), post.getId()));
            if (!alreadyPinned && activePinned != null && activePinned.size() >= PostConstants.PIN_MAX_COUNT) {
                PostEntity oldest = activePinned.getFirst();
                syncPostPinState(oldest, false, null, null, operatorId, now);
                evictedPostId = oldest.getId();
                unpinOldestEvent = eventPublisher.buildEvent(
                        PostConstants.POST_EVENT_UNPIN, oldest, null, operatorId, "", null, null);
            }

            syncPostPinState(post, true, now, expireAt, operatorId, now);
            PostChangeEvent pinEvent = eventPublisher.buildEvent(
                    PostConstants.POST_EVENT_PIN, post, null, operatorId, "", null, null);
            final Long finalEvictedId = evictedPostId;
            final PostChangeEvent finalUnpinEvent = unpinOldestEvent;
            long postId = post.getId();
            txHelper.afterCommit(() -> {
                if (finalEvictedId != null) {
                    postCacheManager.evictPostDetail(finalEvictedId);
                    eventPublisher.publishWithOutboxFallback(finalUnpinEvent);
                }
                postCacheManager.evictPostDetail(postId);
                eventPublisher.publishWithOutboxFallback(pinEvent);
            });
            return new PinResultVO(true, evictedPostId);
        });
    }

    /**
     * 取消置顶（按场景取消时若其余场景仍有生效置顶，则保留主表 {@code is_pinned=true} 并同步剩余置顶时间）。
     */
    public void unpinPost(PostUnpinReqDTO req, long operatorId) {
        if (req == null || req.getId() == null || req.getId() <= 0L) {
            throw new BusinessException(PostErrorCode.PARAM_INVALID, "帖子 ID 必须为正整数");
        }
        txHelper.executeVoid(() -> {
            PostEntity post = requireAlivePost(req.getId());
            long now = Instant.now().getEpochSecond();
            String scene = PostDomainRules.normalizeScene(req.getScene());

            if (!scene.isEmpty()) {
                scenePinMapper.delete(new LambdaQueryWrapper<PostScenePinEntity>()
                        .eq(PostScenePinEntity::getScene, scene)
                        .eq(PostScenePinEntity::getPostRecordId, post.getId()));
                List<PostScenePinEntity> remaining = scenePinMapper.findActiveByPost(post.getId(), now);
                if (remaining != null && !remaining.isEmpty()) {
                    // 另一场景仍存在有效置顶，保留主表置顶态并对齐到最晚过期的剩余场景置顶
                    PostScenePinEntity active = remaining.getFirst();
                    syncPostPinState(post, true, active.getPinnedAt(), active.getExpireAt(), operatorId, now);
                } else {
                    syncPostPinState(post, false, null, null, operatorId, now);
                }
            } else {
                scenePinMapper.delete(new LambdaQueryWrapper<PostScenePinEntity>()
                        .eq(PostScenePinEntity::getPostRecordId, post.getId()));
                syncPostPinState(post, false, null, null, operatorId, now);
            }

            PostChangeEvent unpinEvent = eventPublisher.buildEvent(
                    PostConstants.POST_EVENT_UNPIN, post, null, operatorId, "", null, null);
            long postId = post.getId();
            txHelper.afterCommit(() -> {
                postCacheManager.evictPostDetail(postId);
                eventPublisher.publishWithOutboxFallback(unpinEvent);
            });
        });
    }

    /**
     * 内部查询指定场景当前全部有效置顶列表（供 gateway / community-pool 消费）。
     */
    public List<ActiveScenePinVO> listActiveScenePins(String scene) {
        String normalized = PostDomainRules.normalizeScene(scene);
        if (normalized.isEmpty()) {
            throw new BusinessException(PostErrorCode.PARAM_INVALID, "scene 参数仅支持 discover 或 featured");
        }
        long now = Instant.now().getEpochSecond();
        List<PostScenePinEntity> rows = scenePinMapper.findActiveByScene(normalized, now);
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        List<ActiveScenePinVO> result = new ArrayList<>(rows.size());
        for (PostScenePinEntity row : rows) {
            result.add(new ActiveScenePinVO(
                    row.getPostRecordId(),
                    row.getScene(),
                    PostDomainRules.pinTypeToString(row.getPinType()),
                    row.getPinnedAt() != null ? row.getPinnedAt() : 0L,
                    row.getExpireAt() != null ? row.getExpireAt() : 0L
            ));
        }
        return result;
    }

    private void syncPostPinState(
            PostEntity post,
            boolean pinned,
            Long pinnedAt,
            Long pinnedExpireAt,
            long operatorId,
            long now
    ) {
        post.setIsPinned(pinned);
        post.setPinnedAt(pinnedAt);
        post.setPinnedExpireAt(pinnedExpireAt);
        post.setUpdatedBy(operatorId);
        post.setUpdatedAt(now);
        postMapper.update(null, new LambdaUpdateWrapper<PostEntity>()
                .eq(PostEntity::getId, post.getId())
                .eq(PostEntity::getIsDeleted, false)
                .set(PostEntity::getIsPinned, pinned)
                .set(PostEntity::getPinnedAt, pinnedAt)
                .set(PostEntity::getPinnedExpireAt, pinnedExpireAt)
                .set(PostEntity::getUpdatedBy, operatorId)
                .set(PostEntity::getUpdatedAt, now));
    }

    private PostEntity requireAlivePost(long idOrPostId) {
        PostEntity entity = postMapper.findByIdOrPostId(idOrPostId);
        if (entity == null) {
            throw new BusinessException(PostErrorCode.POST_NOT_FOUND);
        }
        if (Boolean.TRUE.equals(entity.getIsDeleted())) {
            throw new BusinessException(PostErrorCode.POST_ALREADY_DELETED);
        }
        return entity;
    }
}
