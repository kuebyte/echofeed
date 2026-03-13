package com.echofeed.api.pool.dto;

import io.github.kuebyte.base.core.json.JsonStringIdList;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 用户已点击帖子 ID 列表响应体（对应 {@code GET /internal/v1/community/post/clicked}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class ClickedPostsResponse {

    /**
     * 用户近期已点击的帖子 ID 列表
     */
    @JsonProperty("post_ids")
    @JsonStringIdList
    private List<Long> postIds;
}
