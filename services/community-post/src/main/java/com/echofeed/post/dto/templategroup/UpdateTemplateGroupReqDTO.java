package com.echofeed.post.dto.templategroup;

import io.github.kuebyte.base.core.json.JsonStringId;
import io.github.kuebyte.base.core.json.JsonStringIdList;
import com.echofeed.post.common.TemplateAudienceDeserializer;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

import java.util.List;

/**
 * 管理端更新模板组请求 DTO（强类型 {@code Integer targetAudience}）。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class UpdateTemplateGroupReqDTO {

    @NotNull(message = "id 不能为空")
    @Positive(message = "id 必须为正整数")
    @JsonStringId
    private Long id;

    private String name;

    @JsonProperty("target_audience")
    @JsonAlias({"targetAudience"})
    @JsonDeserialize(using = TemplateAudienceDeserializer.class)
    private Integer targetAudience;

    @JsonProperty("remove_item_ids")
    @JsonAlias({"removeItemIds"})
    @JsonStringIdList
    private List<Long> removeItemIds;

    @JsonProperty("operator_id")
    @JsonAlias({"operatorId"})
    @JsonStringId
    private Long operatorId;
}
