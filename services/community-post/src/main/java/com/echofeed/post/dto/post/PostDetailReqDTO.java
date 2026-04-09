package com.echofeed.post.dto.post;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.AssertTrue;
import lombok.Data;

/**
 * 帖子单 ID 动作请求 DTO（用于详情查询、上下架、删除、取消点赞等接口）。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class PostDetailReqDTO {

    @JsonProperty("id")
    @JsonStringId
    private Long id;

    @JsonProperty("post_id")
    @JsonAlias({"postId"})
    @JsonStringId
    private Long postId;

    @JsonProperty("user_id")
    @JsonAlias({"userId"})
    @JsonStringId
    private Long userId;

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
