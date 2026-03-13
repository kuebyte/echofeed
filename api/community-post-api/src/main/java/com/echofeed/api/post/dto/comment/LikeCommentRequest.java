package com.echofeed.api.post.dto.comment;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 评论点赞/取消点赞请求体（对应 {@code POST /internal/v1/community/comments/like}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class LikeCommentRequest {

    /**
     * 目标评论主键 ID
     */
    @NotNull(message = "commentId 不能为空")
    @Positive(message = "commentId 必须为正整数")
    @JsonProperty("commentId")
    @JsonStringId
    private Long commentId;

    /**
     * 点赞动作（仅支持 {@code like} 或 {@code unlike}）
     */
    @NotBlank(message = "action 不能为空")
    @Pattern(regexp = "^(like|unlike)$", message = "action 仅支持 like 或 unlike")
    @JsonProperty("action")
    private String action;
}
