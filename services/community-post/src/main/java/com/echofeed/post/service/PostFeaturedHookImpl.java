package com.echofeed.post.service;

import com.echofeed.post.common.FlexibleTimeParser;
import com.echofeed.post.common.PostFeaturedHook;
import com.echofeed.post.constant.PostConstants;
import com.echofeed.post.entity.PostEntity;
import com.echofeed.post.enums.PostStatus;
import com.echofeed.post.manager.PostCacheManager;
import com.echofeed.post.manager.PostTransactionHelper;
import com.echofeed.post.mapper.PostMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;

/**
 * 帖子精选与积分对账联动钩子实现（供 {@code score} 模块调用，遵循单向解耦契约）。
 */
@Service
@RequiredArgsConstructor
public class PostFeaturedHookImpl implements PostFeaturedHook {

    private final PostMapper postMapper;
    private final PostCacheManager postCacheManager;
    private final PostTransactionHelper txHelper;

    @Override
    public ContentSummary findPostSummary(long postId) {
        PostEntity post = postMapper.findByIdOrPostId(postId);
        if (post == null) {
            return null;
        }
        boolean active = !Boolean.TRUE.equals(post.getIsDeleted())
                && post.getStatus() != null
                && post.getStatus() == PostStatus.PUBLISHED.getCode();
        long authorId = PostDomainRules.resolveOwnerUserId(post);
        long spaceId = post.getSourceSpaceId() != null ? post.getSourceSpaceId() : 0L;
        long pubSec = (post.getPublishedAt() != null && post.getPublishedAt() > 0L)
                ? post.getPublishedAt()
                : (post.getCreatedAt() != null ? post.getCreatedAt() : Instant.now().getEpochSecond());
        OffsetDateTime pubAt = Instant.ofEpochSecond(pubSec).atZone(PostConstants.SHANGHAI_ZONE).toOffsetDateTime();
        return new ContentSummary(post.getId(), "POST", authorId, spaceId, active, pubAt);
    }

    @Override
    public void onPostFeaturedChanged(long postId, boolean featured, OffsetDateTime featuredAt) {
        PostEntity post = postMapper.findByIdOrPostId(postId);
        if (post == null) {
            return;
        }
        OffsetDateTime ts = featured ? (featuredAt != null ? featuredAt : FlexibleTimeParser.nowShanghai()) : null;
        LocalDate monthDate = ts != null
                ? ts.atZoneSameInstant(PostConstants.SHANGHAI_ZONE).toLocalDate().withDayOfMonth(1)
                : null;
        postMapper.updateFeaturedStatus(post.getId(), featured, ts, monthDate, Instant.now().getEpochSecond());
        long resolvedId = post.getId();
        txHelper.afterCommit(() -> postCacheManager.evictPostDetail(resolvedId));
    }
}
