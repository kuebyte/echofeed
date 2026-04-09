package com.echofeed.post.dto.tag;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

/**
 * 标签启停与删除状态变更请求 DTO。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class TagStatusReqDTO {

    @NotNull(message = "id 不能为空")
    @Positive(message = "id 必须为正整数")
    @JsonStringId
    private Long id;

    private String action;
}
