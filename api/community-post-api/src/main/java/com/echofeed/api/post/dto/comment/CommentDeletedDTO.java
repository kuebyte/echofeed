package com.echofeed.api.post.dto.comment;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 删除评论响应 DTO（对应 {@code POST /internal/v1/community/comments/delete}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class CommentDeletedDTO {

    /**
     * 业务场景名称
     */
    @JsonProperty("scene")
    @Builder.Default
    private String scene = "";

    /**
     * 被删除评论主键 ID
     */
    @JsonProperty("commentId")
    @JsonStringId
    private Long commentId;

    /**
     * 删除后的评论状态（固定 {@code deleted}）
     */
    @JsonProperty("status")
    @Builder.Default
    private String status = "deleted";

    /**
     * 本次级联减少的公开可见评论条数
     */
    @JsonProperty("removedPublicCount")
    private long removedPublicCount;
}
