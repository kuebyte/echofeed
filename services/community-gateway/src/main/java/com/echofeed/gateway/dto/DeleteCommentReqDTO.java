package com.echofeed.gateway.dto;

import io.github.kuebyte.base.core.json.StringIdSerializer;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

/**
 * 删除本人评论网关请求体（对应 {@code POST /api/v1/community/comments/delete}）。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class DeleteCommentReqDTO {

    @NotNull(message = "commentId 不能为空")
    @Positive(message = "commentId 必须为正整数")
    @JsonProperty("commentId")
    @JsonSerialize(using = StringIdSerializer.class)
    @JsonDeserialize(using = StrictCanonicalIdDeserializer.class)
    private Long commentId;
}
