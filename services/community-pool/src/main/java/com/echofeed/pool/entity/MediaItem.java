package com.echofeed.pool.entity;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 帖子媒体资源条目（对齐 posts.media JSONB 数组结构，支持图片/视频/其他附件）。
 */
@Data
@NoArgsConstructor
public class MediaItem {

    private String url;
    private int type;
    private int duration;

    @JsonProperty("cover_url")
    private String coverUrl;

    private int width;
    private int height;

    @JsonProperty("file_size")
    private long fileSize;

    private String format;

    public MediaItem(String url, int type) {
        this.url = url;
        this.type = type;
    }
}
