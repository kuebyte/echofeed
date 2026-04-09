package com.echofeed.post.dto.clue;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

/**
 * 线索单 ID 查询请求 DTO。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class ClueIdReqDTO {

    @NotNull(message = "id 不能为空")
    @Positive(message = "id 必须为正整数")
    @JsonStringId
    private Long id;
}
