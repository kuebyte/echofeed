package com.echofeed.post.comment.dto;

import com.echofeed.post.comment.util.CommentStrictIdDeserializer;
import com.echofeed.post.common.StrictBooleanDeserializer;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 帖子级评论开关更新请求 DTO（对应 {@code POST /api/admin/v1/community/posts/comment-setting/update}）。
 */
@Data
@EqualsAndHashCode(callSuper = false)
public class UpdatePostCommentSettingReqDTO extends StrictCommentReqDTO {

    @NotNull(message = "postId 不能为空")
    @Positive(message = "postId 必须为正整数")
    @JsonDeserialize(using = CommentStrictIdDeserializer.PositiveLong.class)
    private Long postId;

    @NotNull(message = "enabled 不能为空")
    @JsonDeserialize(using = StrictBooleanDeserializer.class)
    private Boolean enabled;

    @NotNull(message = "clientRequestId 不能为空")
    @JsonDeserialize(using = CommentStrictIdDeserializer.StrictString.class)
    private String clientRequestId;
}
