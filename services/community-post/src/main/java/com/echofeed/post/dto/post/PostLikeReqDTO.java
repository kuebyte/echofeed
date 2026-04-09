package com.echofeed.post.dto.post;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.AssertTrue;
import lombok.Data;

/**
 * C 端点赞请求 DTO（用户身份严格来自认证上下文，绝不信任请求体中的 {@code user_id}）。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class PostLikeReqDTO {

    @JsonProperty("id")
    @JsonStringId
    private Long id;

    @JsonProperty("post_id")
    @JsonAlias({"postId"})
    @JsonStringId
    private Long postId;

    @JsonProperty("content_source")
    @JsonAlias({"contentSource"})
    private int contentSource;

    public long resolvedId() {
        if (id != null && id > 0L) {
            return id;
        }
        return postId != null ? postId : 0L;
    }

    @AssertTrue(message = "id 必须为正整数")
    public boolean isTargetIdPositive() {
        return resolvedId() > 0L;
    }
}
