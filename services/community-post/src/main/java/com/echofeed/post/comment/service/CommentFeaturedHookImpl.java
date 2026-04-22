package com.echofeed.post.comment.service;

import com.echofeed.post.comment.constant.CommentConstants;
import com.echofeed.post.comment.entity.CommentEntity;
import com.echofeed.post.comment.mapper.CommentMapper;
import com.echofeed.post.common.CommentFeaturedHook;
import com.echofeed.post.common.PostFeaturedHook;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

/**
 * 评论域对外暴露的精选与积分对账钩子实现（已切换为 MyBatis-Plus {@link CommentMapper}）。
 */
@Component
@RequiredArgsConstructor
public class CommentFeaturedHookImpl implements CommentFeaturedHook {

    private static final ZoneId SHANGHAI_ZONE = ZoneId.of("Asia/Shanghai");

    private final CommentMapper commentMapper;

    @Override
    public PostFeaturedHook.ContentSummary findCommentSummary(long commentId) {
        if (commentId <= 0L) {
            return null;
        }
        CommentEntity entity = commentMapper.selectById(commentId);
        if (entity == null) {
            return null;
        }
        boolean active = entity.getDeleted() != null
                && entity.getDeleted() == 0
                && entity.getStatus() != null
                && entity.getStatus() == CommentConstants.STATUS_PUBLISHED;
        OffsetDateTime publishedAt = resolvePublishedAt(entity);
        return new PostFeaturedHook.ContentSummary(
                entity.getId() != null ? entity.getId() : commentId,
                "comment",
                entity.getAuthorId() != null ? entity.getAuthorId() : 0L,
                entity.getAuthorSpaceId() != null ? entity.getAuthorSpaceId() : 0L,
                active,
                publishedAt
        );
    }

    @Override
    public void onCommentFeaturedChanged(long commentId, boolean featured, OffsetDateTime featuredAt) {
        if (commentId <= 0L) {
            return;
        }
        OffsetDateTime effectiveAt = featuredAt != null ? featuredAt : OffsetDateTime.now(ZoneOffset.UTC);
        LocalDate firstFeaturedMonth = effectiveAt.atZoneSameInstant(SHANGHAI_ZONE)
                .toLocalDate()
                .withDayOfMonth(1);
        commentMapper.updateFeaturedStatus(commentId, featured, effectiveAt, firstFeaturedMonth);
    }

    private static OffsetDateTime resolvePublishedAt(CommentEntity entity) {
        if (entity.getPublishedAt() != null && entity.getPublishedAt() > 0L) {
            return OffsetDateTime.ofInstant(Instant.ofEpochSecond(entity.getPublishedAt()), ZoneOffset.UTC);
        }
        if (entity.getCreatedAt() != null) {
            return entity.getCreatedAt().atOffset(ZoneOffset.UTC);
        }
        return OffsetDateTime.now(ZoneOffset.UTC);
    }
}
