package com.echofeed.api.post.dto.comment;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 精选频道单帖评论机会状态 DTO。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class CommentOpportunityDTO {

    /**
     * 当前用户是否仍拥有发表评论的机会
     */
    @JsonProperty("available")
    private boolean available;

    /**
     * 用户已发表的评论 ID（未发表时为 0）
     */
    @JsonProperty("myCommentId")
    @JsonStringId
    private Long myCommentId;
}
