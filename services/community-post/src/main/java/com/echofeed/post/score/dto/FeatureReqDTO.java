package com.echofeed.post.score.dto;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

/**
 * 管理端精选/取消精选请求参数 DTO（兼容 String 与 Number 形态的 64 位 ID）。
 */
@Data
public class FeatureReqDTO {

    /**
     * 内容主键 ID（帖子 ID 或评论 ID）
     */
    @NotNull(message = "invalid id")
    @Positive(message = "invalid id")
    @JsonProperty("id")
    @JsonStringId
    private Long id;
}
