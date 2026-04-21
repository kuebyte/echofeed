package com.echofeed.post.comment.dto;

import com.echofeed.post.comment.util.CommentStrictIdDeserializer;
import com.echofeed.post.common.StrictBooleanDeserializer;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 管理后台场景评论配置更新请求 DTO（{@code newAnonymousEnabled} 仅主发现流允许传递）。
 */
@Data
@EqualsAndHashCode(callSuper = false)
public class UpdateSceneSettingReqDTO extends StrictCommentReqDTO {

    @JsonDeserialize(using = StrictBooleanDeserializer.class)
    private Boolean newAnonymousEnabled;

    @NotNull(message = "enabled 不能为空")
    @JsonDeserialize(using = StrictBooleanDeserializer.class)
    private Boolean enabled;

    @NotNull(message = "expectedVersion 不能为空")
    @PositiveOrZero(message = "expectedVersion 不能为负数")
    @JsonDeserialize(using = CommentStrictIdDeserializer.NonNegativeLong.class)
    private Long expectedVersion;

    @NotNull(message = "clientRequestId 不能为空")
    @JsonDeserialize(using = CommentStrictIdDeserializer.StrictString.class)
    private String clientRequestId;
}
