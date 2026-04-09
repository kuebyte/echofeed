package com.echofeed.post.vo.post;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * 帖子公开作者白名单视图对象（匿名帖自动脱敏为“匿名用户”并隐藏空间归属）。
 */
@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class PostPublicAuthorVO {

    @JsonProperty("displayName")
    @JsonAlias({"display_name"})
    private String displayName;

    @JsonProperty("avatar")
    private String avatar;

    @JsonProperty("space_id")
    @JsonStringId
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Long spaceId;

    @JsonProperty("space_name")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String spaceName;

    @JsonProperty("isSelf")
    @JsonAlias({"is_self"})
    private boolean self;
}
