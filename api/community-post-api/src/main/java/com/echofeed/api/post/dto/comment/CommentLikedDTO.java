package com.echofeed.api.post.dto.comment;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 评论点赞/取消点赞响应 DTO（对应 {@code POST /internal/v1/community/comments/like}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class CommentLikedDTO {

    /**
     * 业务场景名称
     */
    @JsonProperty("scene")
    @Builder.Default
    private String scene = "";

    /**
     * 评论主键 ID
     */
    @JsonProperty("commentId")
    @JsonStringId
    private Long commentId;

    /**
     * 操作后当前用户是否已点赞
     */
    @JsonProperty("likedByMe")
    private boolean likedByMe;

    /**
     * 最新点赞总数
     */
    @JsonProperty("likeCount")
    private long likeCount;

    /**
     * 是否触发前端排序上下文刷新
     */
    @JsonProperty("rankingRefreshRequired")
    private boolean rankingRefreshRequired;
}
