package com.echofeed.post.dto.post;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

/**
 * 管理端帖子置顶请求 DTO。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class PostPinReqDTO {

    @NotNull(message = "id 不能为空")
    @Positive(message = "id 必须为正整数")
    @JsonProperty("id")
    @JsonAlias({"post_id"})
    @JsonStringId
    private Long id;

    private String scene;

    @JsonProperty("pin_type")
    @JsonAlias({"pinType"})
    private String pinType;

    @JsonProperty("expire_at")
    @JsonAlias({"expireAt"})
    private Long expireAt;
}
