package com.echofeed.api.post.dto.clue;

import io.github.kuebyte.base.core.json.JsonStringId;
import io.github.kuebyte.base.core.json.JsonStringIdList;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * C 端提交投稿线索请求体（对应 {@code POST /api/v1/clues}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class SubmitClueRequest {

    /**
     * 是否匿名投稿（严格布尔类型，可选）
     */
    @JsonProperty("anonymousEnabled")
    @JsonAlias({"anonymous_enabled"})
    private Boolean anonymousEnabled;

    /**
     * 意向标签 ID 列表（最多 6 项）
     */
    @Size(max = 6, message = "intent_tags 最多 6 项")
    @JsonProperty("intent_tags")
    @JsonAlias({"intentTags"})
    @JsonStringIdList
    private List<Long> intentTags;

    /**
     * 线索详细描述
     */
    @NotBlank(message = "description 不能为空")
    @Size(max = 20000, message = "description 长度不能超过 20000")
    @JsonProperty("description")
    private String description;

    /**
     * 直传图片 URL 列表（最多 9 张）
     */
    @Size(max = 9, message = "images 最多 9 张")
    @JsonProperty("images")
    private List<String> images;

    /**
     * 联系方式类型（0=未填写，1=电话，2=微信）
     */
    @Min(value = 0, message = "contact_type 范围无效")
    @Max(value = 2, message = "contact_type 范围无效")
    @JsonProperty("contact_type")
    @JsonAlias({"contactType"})
    private int contactType;

    /**
     * 联系方式取值
     */
    @JsonProperty("contact_value")
    @JsonAlias({"contactValue"})
    private String contactValue;

    /**
     * 内容来源编码（1 或 2）
     */
    @Min(value = 1, message = "content_source 必须为 1 或 2")
    @Max(value = 2, message = "content_source 必须为 1 或 2")
    @JsonProperty("content_source")
    @JsonAlias({"contentSource"})
    private int contentSource;

    /**
     * 可选作者名称
     */
    @JsonProperty("author_name")
    @JsonAlias({"authorName"})
    private String authorName;

    /**
     * 可选空间名称
     */
    @JsonProperty("space_name")
    @JsonAlias({"spaceName"})
    private String spaceName;

    /**
     * 可选操作人标识
     */
    @JsonProperty("operator")
    private String operator;

    /**
     * 可选提交用户 ID（网关兼容透传）
     */
    @JsonProperty("user_id")
    @JsonAlias({"userId"})
    @JsonStringId
    private Long userId;
}
