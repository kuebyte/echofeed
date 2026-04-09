package com.echofeed.post.vo.feed;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 管理端触发 Feed 重建接口响应视图对象（{@code POST /api/admin/v1/feed/rebuild}）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class FeedRebuildRespVO {

    @JsonProperty("scene")
    private String scene;

    @JsonProperty("success")
    private boolean success;

    @JsonProperty("result")
    private FeedRebuildResultVO result;

    @JsonProperty("duration")
    private String duration;
}
