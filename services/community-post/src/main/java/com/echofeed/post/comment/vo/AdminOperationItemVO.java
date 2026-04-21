package com.echofeed.post.comment.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;

import java.time.Instant;
import java.util.Map;

/**
 * 管理后台单条评论操作日志项 VO。
 */
@Data
public class AdminOperationItemVO {

    @JsonStringId
    private long id;

    private String action = "";

    @JsonStringId
    private long operatorId;

    private String operatorName = "";

    @JsonStringId
    private long oldPinnedCommentId;

    @JsonStringId
    private long newPinnedCommentId;

    private Instant createdAt;

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private Map<String, Object> beforeState;

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private Map<String, Object> afterState;
}
