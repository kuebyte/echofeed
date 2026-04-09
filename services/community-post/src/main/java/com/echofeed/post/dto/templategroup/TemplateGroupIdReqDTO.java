package com.echofeed.post.dto.templategroup;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

/**
 * 管理端模板组单 ID 操作请求 DTO（详情、启用、停用、删除）。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class TemplateGroupIdReqDTO {

    @NotNull(message = "id 不能为空")
    @Positive(message = "id 必须为正整数")
    @JsonStringId
    private Long id;

    @JsonProperty("operator_id")
    @JsonAlias({"operatorId"})
    @JsonStringId
    private Long operatorId;
}
