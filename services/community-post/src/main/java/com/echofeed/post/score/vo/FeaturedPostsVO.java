package com.echofeed.post.score.vo;

import com.echofeed.post.vo.post.PostDetailVO;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * C 端空间月度精选帖子分页响应 VO（GET /api/v1/community/contribution-rank/featured-posts，强类型 {@link PostDetailVO} 列表）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class FeaturedPostsVO {

    @JsonProperty("space_name")
    private String spaceName = "";

    @JsonProperty("total")
    private long total;

    @JsonProperty("list")
    private List<PostDetailVO> list = new ArrayList<>();

    @JsonProperty("next_cursor")
    private String nextCursor;
}
