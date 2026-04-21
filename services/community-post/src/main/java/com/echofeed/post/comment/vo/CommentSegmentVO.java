package com.echofeed.post.comment.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 评论精准定位分段上下文窗口 VO。
 */
@Data
public class CommentSegmentVO {

    @JsonStringId
    private long parentId;

    @JsonStringId
    private long focusId;

    private List<CommentViewVO> items = new ArrayList<>();

    private boolean hasBefore;

    private String beforeCursor;

    private boolean hasAfter;

    private String afterCursor;

    public static CommentSegmentVO from(long parentId, long focusId, CommentPageVO page) {
        CommentSegmentVO seg = new CommentSegmentVO();
        seg.setParentId(parentId);
        seg.setFocusId(focusId);
        seg.setItems(page.getItems());
        seg.setHasBefore(page.isHasBefore());
        seg.setBeforeCursor(page.getBeforeCursor());
        seg.setHasAfter(page.isHasAfter());
        seg.setAfterCursor(page.getAfterCursor());
        return seg;
    }
}
