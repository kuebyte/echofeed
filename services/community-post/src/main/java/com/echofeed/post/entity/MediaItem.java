package com.echofeed.post.entity;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 帖子媒体资源条目（JSONB 数组元素，映射 PG {@code posts.media}）。
 */
@Data
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class MediaItem {

    @JsonProperty("url")
    private String url;

    /**
     * 媒体类型：1=图片 2=视频 3=其他
     */
    @JsonProperty("type")
    private Integer type;

    /**
     * 视频时长（秒，选填）
     */
    @JsonProperty("duration")
    private Integer duration;

    @JsonProperty("cover_url")
    @JsonAlias({"coverUrl"})
    private String coverUrl;

    @JsonProperty("width")
    private Integer width;

    @JsonProperty("height")
    private Integer height;

    @JsonProperty("file_size")
    @JsonAlias({"fileSize"})
    private Long fileSize;

    @JsonProperty("format")
    private String format;

    public MediaItem(String url, Integer type) {
        this.url = url;
        this.type = type;
    }
}
