package com.echofeed.api.post.dto.post;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 帖子统计指标 DTO。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class PostStatsDTO {

    /**
     * 帖子主键 ID
     */
    @JsonProperty("post_id")
    @JsonStringId
    private Long postId;

    /**
     * 有效阅读 UV
     */
    @JsonProperty("valid_view_count")
    private long validViewCount;

    /**
     * 完读 UV
     */
    @JsonProperty("finish_read_count")
    private long finishReadCount;

    /**
     * 真实点赞数
     */
    @JsonProperty("real_like_count")
    private long realLikeCount;

    /**
     * 累计曝光数
     */
    @JsonProperty("exposure_count")
    private long exposureCount;

    /**
     * 页面浏览 PV
     */
    @JsonProperty("page_view_count")
    private long pageViewCount;
}
