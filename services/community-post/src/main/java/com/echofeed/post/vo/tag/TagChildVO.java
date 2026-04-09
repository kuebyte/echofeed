package com.echofeed.post.vo.tag;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 标签树子节点视图对象。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class TagChildVO {

    @JsonProperty("id")
    @JsonStringId
    private Long id;

    @JsonProperty("name")
    private String name;

    @JsonProperty("target_audience")
    private int targetAudience;
}
