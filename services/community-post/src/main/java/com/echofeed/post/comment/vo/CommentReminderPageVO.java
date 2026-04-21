package com.echofeed.post.comment.vo;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 站内互动提醒分页响应 VO。
 */
@Data
public class CommentReminderPageVO {

    private long unreadCount;
    private String scene = "";
    private List<CommentReminderItemVO> items = new ArrayList<>();
    private boolean hasMore;
    private String nextCursor;
}
