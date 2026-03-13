package com.echofeed.api.post.dto.rank;

import com.echofeed.api.post.dto.post.PostDetailDTO;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * 指定空间月度精选帖子分页响应 DTO（对应 {@code GET /api/v1/community/contribution-rank/featured-posts}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class FeaturedPostsResponseDTO {

    /**
     * 空间名称
     */
    @JsonProperty("space_name")
    @Builder.Default
    private String spaceName = "";

    /**
     * 空间当月精选帖子总数
     */
    @JsonProperty("total")
    private long total;

    /**
     * 当前页强类型帖子详情列表
     */
    @JsonProperty("list")
    @Builder.Default
    private List<PostDetailDTO> list = new ArrayList<>();

    /**
     * 下一页游标
     */
    @JsonProperty("next_cursor")
    private String nextCursor;
}
