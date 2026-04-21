package com.echofeed.post.comment.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import io.github.kuebyte.base.core.json.JsonStringIdList;
import com.echofeed.post.comment.constant.CommentConstants;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 主发现流评论精准定位响应 VO。
 */
@Data
public final class DiscoverCommentLocateVO implements CommentLocateVO {

    private String scene = CommentConstants.SCENE_DISCOVER;

    private String targetStatus = CommentConstants.TARGET_UNAVAILABLE;

    @JsonStringId
    private long targetCommentId;

    @JsonStringId
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Long rootCommentId;

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String rankingContext = "";

    @JsonStringIdList
    private List<Long> pathIds = new ArrayList<>();

    private List<CommentSegmentVO> segments = new ArrayList<>();

    private CommentReplyToVO replyTo;
}
