package com.echofeed.post.comment.vo;

import lombok.Data;

import java.time.Instant;

/**
 * 管理后台评论审核记录项 VO。
 */
@Data
public class AdminAuditItemVO {

    private String provider = "";
    private String result = "";
    private String reasonCode = "";
    private String policyVersion = "";
    private Instant createdAt;
}
