package com.echofeed.post.vo.post;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.echofeed.post.vo.tag.TagVO;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.List;

/**
 * 运营数据看板单条帖子指标视图对象。
 */
@Data
public class DashboardPostVO {

    @JsonProperty("post_id")
    @JsonStringId
    private Long postId;

    @JsonProperty("title")
    private String title;

    @JsonProperty("tags")
    private List<TagVO> tags;

    @JsonProperty("published_at")
    private String publishedAt;

    @JsonProperty("target_audience")
    private List<Integer> targetAudience;

    @JsonProperty("content_source")
    private int contentSource;

    @JsonProperty("source_space")
    private String sourceSpace;

    @JsonProperty("source_author")
    private String sourceAuthor;

    @JsonProperty("exposure_count")
    private long exposureCount;

    @JsonProperty("valid_view_count")
    private long validViewCount;

    @JsonProperty("click_count")
    private long clickCount;

    @JsonProperty("like_count")
    private long likeCount;

    @JsonProperty("finish_read_count")
    private long finishReadCount;

    @JsonProperty("avg_stay_duration_sec")
    private double avgStayDurationSec;

    @JsonProperty("click_rate")
    private double clickRate;

    @JsonProperty("like_rate")
    private double likeRate;

    @JsonProperty("finish_read_rate")
    private double finishReadRate;
}
