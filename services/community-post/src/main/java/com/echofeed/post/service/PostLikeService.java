package com.echofeed.post.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import io.github.kuebyte.base.core.exception.BusinessException;
import com.echofeed.post.constant.PostConstants;
import com.echofeed.post.entity.PostEntity;
import com.echofeed.post.entity.PostLikeCountsRow;
import com.echofeed.post.entity.PostLikeRecordEntity;
import com.echofeed.post.enums.PostErrorCode;
import com.echofeed.post.enums.PostStatus;
import com.echofeed.post.manager.PostCacheManager;
import com.echofeed.post.manager.PostTransactionHelper;
import com.echofeed.post.mapper.PostLikeRecordMapper;
import com.echofeed.post.mapper.PostMapper;
import com.echofeed.post.mq.PostChangeEvent;
import com.echofeed.post.mq.PostEventPublisher;
import com.echofeed.post.vo.post.LikeResultVO;
import com.echofeed.post.vo.post.LikeStatusMapVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 帖子点赞、取消点赞与点赞状态查询服务：
 * <ul>
 *     <li>限流前置在数据库事务之外，避免触发限流占用连接；</li>
 *     <li>点赞计数更新使用 PostgreSQL {@code UPDATE ... RETURNING} 原子回传最新计数值；</li>
 *     <li>Redis 缓存同步、详情缓存失效与 Kafka 事件发布统一在 {@code afterCommit} 阶段触发；</li>
 *     <li>批量点赞态查询内部统一返回 {@code Set<Long>}，Redis 侧走外置 Lua {@code SMISMEMBER}。</li>
 * </ul>
 */
@Service
public class PostLikeService {

    private final PostMapper postMapper;
    private final PostLikeRecordMapper likeRecordMapper;
    private final PostCacheManager postCacheManager;
    private final PostEventPublisher eventPublisher;
    private final PostTransactionHelper txHelper;

    @Autowired
    public PostLikeService(
            PostMapper postMapper,
            PostLikeRecordMapper likeRecordMapper,
            PostCacheManager postCacheManager,
            PostEventPublisher eventPublisher,
            PostTransactionHelper txHelper
    ) {
        this.postMapper = postMapper;
        this.likeRecordMapper = likeRecordMapper;
        this.postCacheManager = postCacheManager;
        this.eventPublisher = eventPublisher;
        this.txHelper = txHelper;
    }

    /**
     * 供单元测试简化构造。
     */
    public PostLikeService(
            PostMapper postMapper,
            PostLikeRecordMapper likeRecordMapper,
            PostCacheManager postCacheManager,
            PostEventPublisher eventPublisher
    ) {
        this(postMapper, likeRecordMapper, postCacheManager, eventPublisher, PostTransactionHelper.noOp());
    }

    /**
     * 对指定帖子执行点赞（幂等重复点赞不重复累加）。
     */
    public LikeResultVO likePost(long idOrPostId, long userId, int contentSource) {
        if (userId <= 0L) {
            throw new BusinessException(PostErrorCode.LIKE_USER_ID_REQUIRED);
        }
        // 限流前置在数据库事务外执行
        if (!postCacheManager.allowLikeAction(userId)) {
            throw new BusinessException(PostErrorCode.RATE_LIMITED);
        }
        return txHelper.execute(() -> {
            PostEntity post = postMapper.findByIdOrPostId(idOrPostId);
            if (post == null || Boolean.TRUE.equals(post.getIsDeleted())) {
                throw new BusinessException(PostErrorCode.LIKE_POST_NOT_FOUND);
            }
            if (post.getStatus() == null || post.getStatus() != PostStatus.PUBLISHED.getCode()) {
                throw new BusinessException(PostErrorCode.LIKE_POST_NOT_PUBLISHED);
            }

            long now = Instant.now().getEpochSecond();
            int inserted = likeRecordMapper.insertIgnore(post.getId(), userId, (short) Math.max(contentSource, 0), now);
            if (inserted > 0) {
                PostLikeCountsRow counts = postMapper.incLikeCountReturning(post.getId(), now);
                if (counts != null && counts.realLikeCount() != null && counts.displayLikeCount() != null) {
                    post.setRealLikeCount(counts.realLikeCount());
                    post.setDisplayLikeCount(counts.displayLikeCount());
                } else {
                    int nextReal = (post.getRealLikeCount() != null ? post.getRealLikeCount() : 0) + 1;
                    post.setRealLikeCount(nextReal);
                    post.setDisplayLikeCount((post.getBaseLikeCount() != null ? post.getBaseLikeCount() : 0) + nextReal);
                }
                PostChangeEvent event = eventPublisher.buildEvent(
                        PostConstants.POST_EVENT_LIKE, post, null, userId, "", null, null);
                long postId = post.getId();
                txHelper.afterCommit(() -> {
                    postCacheManager.onLikeAdded(userId, postId);
                    postCacheManager.evictPostDetail(postId);
                    eventPublisher.publishWithOutboxFallback(event);
                });
            }
            int shelfStatus = PostStatus.toShelfStatus(
                    post.getStatus() != null ? post.getStatus() : PostStatus.PUBLISHED.getCode());
            return new LikeResultVO(
                    true,
                    true,
                    inserted == 0,
                    false,
                    post.getDisplayLikeCount() != null ? post.getDisplayLikeCount() : 0,
                    post.getRealLikeCount() != null ? post.getRealLikeCount() : 0,
                    shelfStatus
            );
        });
    }

    /**
     * 对指定帖子取消点赞（未点赞时幂等返回 {@code not_liked=true}）。
     */
    public LikeResultVO unlikePost(long idOrPostId, long userId) {
        if (userId <= 0L) {
            throw new BusinessException(PostErrorCode.LIKE_USER_ID_REQUIRED);
        }
        if (!postCacheManager.allowLikeAction(userId)) {
            throw new BusinessException(PostErrorCode.RATE_LIMITED);
        }
        return txHelper.execute(() -> {
            PostEntity post = postMapper.findByIdOrPostId(idOrPostId);
            if (post == null || Boolean.TRUE.equals(post.getIsDeleted())) {
                throw new BusinessException(PostErrorCode.LIKE_POST_NOT_FOUND);
            }

            long now = Instant.now().getEpochSecond();
            int deleted = likeRecordMapper.delete(new LambdaQueryWrapper<PostLikeRecordEntity>()
                    .eq(PostLikeRecordEntity::getPostId, post.getId())
                    .eq(PostLikeRecordEntity::getUserId, userId));
            if (deleted > 0) {
                PostLikeCountsRow counts = postMapper.decLikeCountReturning(post.getId(), now);
                if (counts != null && counts.realLikeCount() != null && counts.displayLikeCount() != null) {
                    post.setRealLikeCount(counts.realLikeCount());
                    post.setDisplayLikeCount(counts.displayLikeCount());
                } else {
                    int nextReal = Math.max((post.getRealLikeCount() != null ? post.getRealLikeCount() : 0) - 1, 0);
                    post.setRealLikeCount(nextReal);
                    post.setDisplayLikeCount((post.getBaseLikeCount() != null ? post.getBaseLikeCount() : 0) + nextReal);
                }
                PostChangeEvent event = eventPublisher.buildEvent(
                        PostConstants.POST_EVENT_UNLIKE, post, null, userId, "", null, null);
                long postId = post.getId();
                txHelper.afterCommit(() -> {
                    postCacheManager.onLikeRemoved(userId, postId);
                    postCacheManager.evictPostDetail(postId);
                    eventPublisher.publishWithOutboxFallback(event);
                });
            }
            int shelfStatus = PostStatus.toShelfStatus(
                    post.getStatus() != null ? post.getStatus() : PostStatus.UNPUBLISHED.getCode());
            return new LikeResultVO(
                    true,
                    false,
                    false,
                    deleted == 0,
                    post.getDisplayLikeCount() != null ? post.getDisplayLikeCount() : 0,
                    post.getRealLikeCount() != null ? post.getRealLikeCount() : 0,
                    shelfStatus
            );
        });
    }

    /**
     * 判断单个用户是否点赞指定帖子（缓存未命中时回源 PG 并原子预热）。
     */
    public boolean isUserLiked(long userId, long postId) {
        if (userId <= 0L || postId <= 0L) {
            return false;
        }
        Boolean cached = postCacheManager.isLikedIfCached(userId, postId);
        if (cached != null) {
            return cached;
        }
        List<Long> allLiked = likeRecordMapper.findAllLikedPostIdsByUser(userId);
        List<Long> safeLiked = allLiked != null ? allLiked : List.of();
        postCacheManager.warmUserLikeSet(userId, safeLiked);
        return safeLiked.contains(postId);
    }

    /**
     * 批量获取用户在目标帖子列表中已点赞的帖子 ID 集合（优先命中 Redis {@code SMISMEMBER} 外置 Lua）。
     */
    public Set<Long> batchGetLikedPostIds(long userId, Collection<Long> postIds) {
        if (userId <= 0L || postIds == null || postIds.isEmpty()) {
            return Collections.emptySet();
        }
        Set<Long> cached = postCacheManager.batchGetLikedPostIdsIfCached(userId, postIds);
        if (cached != null) {
            return cached;
        }
        List<Long> allLiked = likeRecordMapper.findAllLikedPostIdsByUser(userId);
        List<Long> safeLiked = allLiked != null ? allLiked : List.of();
        postCacheManager.warmUserLikeSet(userId, safeLiked);
        Set<Long> allSet = new HashSet<>(safeLiked);
        Set<Long> matched = new HashSet<>();
        for (Long pid : postIds) {
            if (pid != null && pid > 0L && allSet.contains(pid)) {
                matched.add(pid);
            }
        }
        return matched;
    }

    /**
     * 批量查询指定用户对一组帖子的点赞状态响应视图（外部 HTTP 键为十进制字符串 post_id）。
     */
    public LikeStatusMapVO batchLikeStatus(List<Long> postIds, long userId) {
        if (postIds == null || postIds.isEmpty() || postIds.size() > PostConstants.BATCH_DETAIL_MAX_IDS) {
            throw new BusinessException(PostErrorCode.LIKE_BATCH_IDS_REQUIRED);
        }
        if (userId <= 0L) {
            throw new BusinessException(PostErrorCode.LIKE_USER_ID_REQUIRED);
        }
        Set<Long> likedIds = batchGetLikedPostIds(userId, postIds);
        Map<String, Boolean> out = new LinkedHashMap<>(postIds.size());
        for (Long pid : postIds) {
            if (pid != null && pid > 0L) {
                out.put(Long.toString(pid), likedIds.contains(pid));
            }
        }
        return new LikeStatusMapVO(out);
    }
}
