package com.echofeed.api.pool.dto;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 单条用户-帖子累计曝光计数条目。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class ExposureItemDTO {

    /**
     * 帖子主键 ID
     */
    @JsonProperty("post_id")
    @JsonStringId
    private Long postId;

    /**
     * 该用户对该帖子的累计曝光次数
     */
    @JsonProperty("exposure_count")
    private long exposureCount;
}
