package com.echofeed.post.score.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 管理端精选/取消精选操作响应 VO（严格保留 {@code isFeatured} / {@code firstFeaturedAt} 驼峰键契约）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class FeatureVO {

    @JsonProperty("id")
    @JsonStringId
    private Long id;

    @JsonProperty("isFeatured")
    private boolean featured;

    @JsonProperty("firstFeaturedAt")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Long firstFeaturedAt;
}
