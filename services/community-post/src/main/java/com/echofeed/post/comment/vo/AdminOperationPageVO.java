package com.echofeed.post.comment.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * 管理后台单条评论操作日志分页响应 VO。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AdminOperationPageVO {

    private List<AdminOperationItemVO> items = new ArrayList<>();
    private long total;
    private int page;
    private int pageSize;
}
