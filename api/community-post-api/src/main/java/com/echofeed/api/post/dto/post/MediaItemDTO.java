package com.echofeed.api.post.dto.post;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 帖子媒体资源条目 DTO（图片或视频元素）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class MediaItemDTO {

    /**
     * 媒体资源访问地址
     */
    @JsonProperty("url")
    private String url;

    /**
     * 媒体类型（1=图片，2=视频，3=其他）
     */
    @JsonProperty("type")
    private Integer type;

    /**
     * 视频时长（秒，选填）
     */
    @JsonProperty("duration")
    private Integer duration;

    /**
     * 视频封面地址（选填）
     */
    @JsonProperty("cover_url")
    @JsonAlias({"coverUrl"})
    private String coverUrl;

    /**
     * 媒体像素宽度
     */
    @JsonProperty("width")
    private Integer width;

    /**
     * 媒体像素高度
     */
    @JsonProperty("height")
    private Integer height;

    /**
     * 文件字节大小
     */
    @JsonProperty("file_size")
    @JsonAlias({"fileSize"})
    private Long fileSize;

    /**
     * 文件格式扩展名
     */
    @JsonProperty("format")
    private String format;
}
