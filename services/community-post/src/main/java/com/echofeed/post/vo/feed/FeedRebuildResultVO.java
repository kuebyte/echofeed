package com.echofeed.post.vo.feed;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Feed 倒排全量重建单次执行明细（严格保持既有 JSON 字段契约）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class FeedRebuildResultVO {

    @JsonProperty("scene")
    private String scene;

    @JsonProperty("scanned_posts")
    private long scannedPosts;

    @JsonProperty("written_zset_members")
    private long writtenZsetMembers;

    @JsonProperty("written_hashes")
    private long writtenHashes;

    @JsonProperty("duration_ms")
    private long durationMs;
}
