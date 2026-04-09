package com.echofeed.post.dto.tag;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

/**
 * 更新标签分类请求 DTO。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class UpdateTagCategoryReqDTO {

    @NotNull(message = "id 不能为空")
    @Positive(message = "id 必须为正整数")
    @JsonStringId
    private Long id;

    private String name;

    @JsonProperty("target_audience")
    @JsonAlias({"targetAudience"})
    private Integer targetAudience;

    @JsonProperty("sort_order")
    @JsonAlias({"sortOrder"})
    private Integer sortOrder;
}
