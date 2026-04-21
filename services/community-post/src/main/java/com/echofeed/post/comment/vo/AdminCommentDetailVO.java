package com.echofeed.post.comment.vo;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.ArrayList;
import java.util.List;

/**
 * 管理后台评论详情响应 VO（含最近最多 50 条审核记录与最近最多 50 条管理操作日志）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class AdminCommentDetailVO extends AdminCommentItemVO {

    private List<AdminAuditItemVO> auditRecords = new ArrayList<>();
    private List<AdminOperationItemVO> recentOperations = new ArrayList<>();
}
