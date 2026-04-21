package com.echofeed.post.comment.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 帖子级评论开关变更响应 VO。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class PostSettingMutationVO {

    @JsonStringId
    private long operationId;

    @JsonStringId
    private long postId;

    private boolean commentsEnabled;
}
