package com.echofeed.post.comment.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;

/**
 * 管理后台评论治理变更响应 VO（纯对外响应模型，不夹带内部通知字段）。
 */
@Data
public class AdminMutationVO {

    @JsonStringId
    private long operationId;

    @JsonStringId
    private long commentId;

    @JsonStringId
    private long oldPinnedCommentId;

    @JsonStringId
    private long newPinnedCommentId;

    private boolean enabled;

    private long version;

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String status = "";
}
