package com.echofeed.post.dto.clue;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.echofeed.post.common.StrictBooleanDeserializer;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

/**
 * 管理端线索状态更新请求 DTO（兼容历史校验：若调用方传入 {@code anonymousEnabled} 仍校验其布尔类型并忽略变更）。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class UpdateClueStatusReqDTO {

    @NotNull(message = "id 不能为空")
    @Positive(message = "id 必须为正整数")
    @JsonStringId
    private Long id;

    private int status;

    private String note;

    @JsonProperty("anonymousEnabled")
    @JsonAlias({"anonymous_enabled"})
    @JsonDeserialize(using = StrictBooleanDeserializer.class)
    private Boolean anonymousEnabled;
}
