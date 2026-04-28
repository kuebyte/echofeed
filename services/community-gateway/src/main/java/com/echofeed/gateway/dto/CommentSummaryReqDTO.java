package com.echofeed.gateway.dto;

import io.github.kuebyte.base.core.json.StringIdListSerializer;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 批量查询帖子评论摘要网关请求体（对应 {@code POST /api/v1/community/comments/summary}）。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class CommentSummaryReqDTO {

    @NotEmpty(message = "postIds 不能为空")
    @Size(max = 100, message = "postIds 单次最多 100 个")
    @JsonProperty("postIds")
    @JsonSerialize(using = StringIdListSerializer.class)
    @JsonDeserialize(using = StrictCanonicalIdListDeserializer.class)
    private List<@NotNull(message = "postId 不能为空") @Positive(message = "postId 必须为正整数") Long> postIds;
}
