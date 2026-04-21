package com.echofeed.post.comment.vo;

import com.echofeed.post.comment.constant.CommentConstants;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 精选场景评论列表专用返回 VO（含 summary、hasMore、nextCursor）。
 */
@Data
public final class FeaturedCommentListVO implements CommentListPayloadVO {

    private String scene = CommentConstants.SCENE_FEATURED;
    private CommentSummaryItemVO summary;
    private String rankingContext = "";
    private List<CommentViewVO> items = new ArrayList<>();
    private boolean hasMore;
    private String nextCursor = "";
}
