package com.echofeed.post.comment.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * 管理后台评论分页列表响应 VO。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AdminManagePageVO {

    private List<AdminCommentItemVO> items = new ArrayList<>();
    private long total;
    private int page;
    private int pageSize;

    @JsonStringId
    private long snapshotId;
}
