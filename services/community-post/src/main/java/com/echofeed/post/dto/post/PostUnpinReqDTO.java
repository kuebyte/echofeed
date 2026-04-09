package com.echofeed.post.dto.post;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

/**
 * 管理端取消帖子置顶请求 DTO。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class PostUnpinReqDTO {

    @NotNull(message = "id 不能为空")
    @Positive(message = "id 必须为正整数")
    @JsonProperty("id")
    @JsonAlias({"post_id"})
    @JsonStringId
    private Long id;

    private String scene;
}
