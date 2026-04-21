package com.echofeed.post.comment.entity.projection;

import com.echofeed.post.comment.util.CommentSortKey;
import lombok.Data;

/**
 * 评论三层双向游标分页 XML 查询参数对象。
 */
@Data
public class CommentCursorQueryParam {

    private String scene;
    private long postId;
    private long rootId;
    private long actorId;
    private long cutoffId;
    private long pinId;
    private long pinRootId;
    private long hotId;
    private long hotRootId;
    private int limit;
    private CommentSortKey anchor;
    private String direction;

    /**
     * 计算一级或二级分页使用的置顶层目标 ID。
     */
    public long getFirstTargetId() {
        if (rootId == 0L) {
            return pinRootId > 0L ? pinRootId : pinId;
        }
        return pinId;
    }

    /**
     * 计算一级或二级分页使用的热门层目标 ID。
     */
    public long getHotTargetId() {
        return rootId == 0L ? hotRootId : hotId;
    }

    /**
     * 判断当前是否为向上翻页（before）。
     */
    public boolean isBefore() {
        return "before".equals(direction);
    }

    /**
     * 判断当前是否为精选频道查询。
     */
    public boolean isFeatured() {
        return "featured".equals(scene);
    }

    /**
     * 获取锚点点赞数取反值（匹配 SQL {@code -COALESCE(e.like_count, 0)} 排序键）。
     */
    public long getNegAnchorLikeCount() {
        return anchor != null ? -anchor.likeCount() : 0L;
    }
}
