package com.echofeed.gateway.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 帖子关联标签视图对象，全部 64-bit ID 统一序列化为十进制字符串。
 */
@Data
@NoArgsConstructor
public class PostTagVO {

    @JsonProperty("id")
    @JsonStringId
    private Long id = 0L;

    @JsonProperty("name")
    private String name = "";

    @JsonProperty("category_id")
    @JsonStringId
    private Long categoryId = 0L;

    public PostTagVO(Long id, String name, Long categoryId) {
        this.id = id != null ? id : 0L;
        this.name = name != null ? name : "";
        this.categoryId = categoryId != null ? categoryId : 0L;
    }

    public Long getId() {
        return id != null ? id : 0L;
    }

    public String getName() {
        return name != null ? name : "";
    }

    public Long getCategoryId() {
        return categoryId != null ? categoryId : 0L;
    }
}
