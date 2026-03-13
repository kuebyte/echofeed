package com.echofeed.api.post.dto.comment;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 删除本人评论请求体（对应 {@code POST /internal/v1/community/comments/delete}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class DeleteCommentRequest {

    /**
     * 待删除评论主键 ID
     */
    @NotNull(message = "commentId 不能为空")
    @Positive(message = "commentId 必须为正整数")
    @JsonProperty("commentId")
    @JsonStringId
    private Long commentId;
}
