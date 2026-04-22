package com.echofeed.post.comment.manager;

import java.time.Instant;

/**
 * 评论内容同步审核提供方统一扩展接口。
 */
@FunctionalInterface
public interface CommentAuditProvider {

    /**
     * 对评论纯文本执行同步审核。
     *
     * @param content  已规范化的评论正文
     * @param deadline 本次审核截止时间点（用于外部调用超时控制）
     * @return 审核结论结果（严禁向外泄露正文原文）
     */
    CommentAuditResult check(String content, Instant deadline);
}
