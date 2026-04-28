package com.echofeed.gateway.dto;

import io.github.kuebyte.base.core.json.StringIdSerializer;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import lombok.Data;

/**
 * 评论点赞/取消点赞网关请求体（对应 {@code POST /api/v1/community/comments/like}）。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class LikeCommentReqDTO {

    @NotNull(message = "commentId 不能为空")
    @Positive(message = "commentId 必须为正整数")
    @JsonProperty("commentId")
    @JsonSerialize(using = StringIdSerializer.class)
    @JsonDeserialize(using = StrictCanonicalIdDeserializer.class)
    private Long commentId;

    @NotBlank(message = "action 不能为空")
    @Pattern(regexp = "^(like|unlike)$", message = "action 仅支持 like 或 unlike")
    @JsonProperty("action")
    private String action;
}
