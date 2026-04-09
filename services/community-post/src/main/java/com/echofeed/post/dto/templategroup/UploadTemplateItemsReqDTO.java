package com.echofeed.post.dto.templategroup;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

import java.util.List;

/**
 * 管理端向模板组批量追加素材项请求 DTO。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class UploadTemplateItemsReqDTO {

    @NotNull(message = "template_group_id 不能为空")
    @Positive(message = "template_group_id 必须为正整数")
    @JsonProperty("template_group_id")
    @JsonAlias({"groupId", "templateGroupId"})
    @JsonStringId
    private Long templateGroupId;

    @Valid
    private List<TemplateItemReqDTO> items;

    @JsonProperty("image_urls")
    @JsonAlias({"imageUrls"})
    private List<String> imageUrls;

    @JsonProperty("operator_id")
    @JsonAlias({"operatorId"})
    @JsonStringId
    private Long operatorId;
}
