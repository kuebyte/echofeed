package com.echofeed.post.comment.vo;

import com.echofeed.post.comment.constant.CommentConstants;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 精选频道评论精准定位响应 VO（严格仅输出 {@code targetStatus / before / target / after} 四个字段）。
 */
@Data
public final class FeaturedCommentLocateVO implements CommentLocateVO {

    private String targetStatus = CommentConstants.TARGET_UNAVAILABLE;

    private List<CommentViewVO> before = new ArrayList<>();

    private CommentViewVO target;

    private List<CommentViewVO> after = new ArrayList<>();
}
