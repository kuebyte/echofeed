package com.echofeed.post.dto.templategroup;

import io.github.kuebyte.base.core.json.JsonStringId;
import io.github.kuebyte.base.core.json.JsonStringIdList;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

import java.util.List;

/**
 * 管理端批量删除模板组素材项请求 DTO。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class DeleteTemplateItemsReqDTO {

    @NotNull(message = "template_group_id 不能为空")
    @Positive(message = "template_group_id 必须为正整数")
    @JsonProperty("template_group_id")
    @JsonAlias({"groupId", "templateGroupId"})
    @JsonStringId
    private Long templateGroupId;

    @JsonProperty("item_ids")
    @JsonAlias({"itemIds"})
    @JsonStringIdList
    private List<Long> itemIds;

    @JsonProperty("operator_id")
    @JsonAlias({"operatorId"})
    @JsonStringId
    private Long operatorId;
}
