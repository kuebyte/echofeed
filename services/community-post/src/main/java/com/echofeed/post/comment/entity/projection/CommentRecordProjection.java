package com.echofeed.post.comment.entity.projection;

import com.echofeed.post.comment.entity.CommentEntity;
import lombok.Data;

/**
 * 评论联查扩展投影（承载主评论实体、扩展计数、点赞态、父级作者信息及排序层级）。
 */
@Data
public class CommentRecordProjection {

    private CommentEntity comment = new CommentEntity();
    private int tier;
    private Long extId;
    private long likeCount;
    private long directReplyCount;
    private long replyCount;
    private boolean likedByMe;
    private long parentAuthorId;
    private String parentAuthorName = "";
    private boolean parentAnonymous;
    private Long parentAnonymousNo;
}
