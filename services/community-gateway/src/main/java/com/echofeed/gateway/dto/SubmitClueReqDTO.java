package com.echofeed.gateway.dto;

import io.github.kuebyte.base.core.json.JsonStringIdList;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 投稿线索 JSON 提交请求体（对应 {@code POST /api/v1/community/clues} 的 JSON 兼容入口）。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class SubmitClueReqDTO {

    /**
     * 是否匿名投稿（默认 false）
     */
    @JsonProperty("anonymousEnabled")
    @JsonAlias({"anonymous_enabled"})
    private Boolean anonymousEnabled;

    /**
     * 线索正文描述（必填，Unicode 字符数上限由 ClueService 精确校验并输出 description_too_long）
     */
    @NotBlank(message = "参数错误：description 必填")
    @JsonProperty("description")
    private String description;

    /**
     * 意向标签 ID 列表（最多 6 项）
     */
    @Size(max = 6, message = "参数错误：意向标签最多 6 项")
    @JsonProperty("intent_tags")
    @JsonAlias({"intentTags"})
    @JsonStringIdList
    private List<Long> intentTags;

    /**
     * 联系方式类型（1=电话，2=微信；填写 contact_value 时必填）
     */
    @Min(value = 0, message = "参数错误：联系方式类型仅支持电话/微信")
    @Max(value = 2, message = "参数错误：联系方式类型仅支持电话/微信")
    @JsonProperty("contact_type")
    @JsonAlias({"contactType"})
    private Integer contactType;

    /**
     * 联系方式值
     */
    @JsonProperty("contact_value")
    @JsonAlias({"contactValue"})
    private String contactValue;

    /**
     * 内容来源（必填，仅支持 1 或 2）
     */
    @NotNull(message = "参数错误：content_source 必填")
    @Min(value = 1, message = "参数错误：内容来源仅支持 1 或 2")
    @Max(value = 2, message = "参数错误：内容来源仅支持 1 或 2")
    @JsonProperty("content_source")
    @JsonAlias({"contentSource"})
    private Integer contentSource;

    /**
     * 预签名直传后的图片 URL 列表（兼容 images 与 image_urls 字段名）
     */
    @JsonProperty("images")
    @JsonAlias({"image_urls", "imageUrls"})
    private List<String> imageUrls;
}
