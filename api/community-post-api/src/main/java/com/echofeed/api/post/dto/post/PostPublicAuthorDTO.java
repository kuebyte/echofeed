package com.echofeed.api.post.dto.post;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 帖子公开作者展示白名单 DTO（遵循前端驼峰与空间混合字段契约）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class PostPublicAuthorDTO {

    /**
     * 展示名称（匿名帖输出匿名代称）
     */
    @JsonProperty("displayName")
    @JsonAlias({"display_name"})
    private String displayName;

    /**
     * 作者头像地址
     */
    @JsonProperty("avatar")
    private String avatar;

    /**
     * 作者所属空间 ID（匿名帖省略）
     */
    @JsonProperty("space_id")
    @JsonStringId
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Long spaceId;

    /**
     * 作者所属空间名称（匿名帖省略）
     */
    @JsonProperty("space_name")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String spaceName;

    /**
     * 当前访问者是否为该帖作者本人
     */
    @JsonProperty("isSelf")
    @JsonAlias({"is_self"})
    private Boolean self;
}
