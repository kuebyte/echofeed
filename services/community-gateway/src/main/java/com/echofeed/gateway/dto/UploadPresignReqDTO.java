package com.echofeed.gateway.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 媒体预签名直传请求体（对应 {@code POST /api/v1/upload/universal-presigned-url}，兼容 snake_case 与 camelCase）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class UploadPresignReqDTO {

    /**
     * 业务类型（community_clue / community_post / community_avatar / community_media）
     */
    @JsonProperty("business_type")
    @JsonAlias({"businessType"})
    private String businessType;

    /**
     * 原始文件名（与 content_type 至少填写一项）
     */
    @JsonProperty("file_name")
    @JsonAlias({"fileName"})
    private String fileName;

    /**
     * 媒体 MIME 类型（与 file_name 至少填写一项）
     */
    @JsonProperty("content_type")
    @JsonAlias({"contentType"})
    private String contentType;

    /**
     * 文件字节大小（非负整数）
     */
    @PositiveOrZero(message = "参数错误：file_size 不能为负数")
    @JsonProperty("file_size")
    @JsonAlias({"fileSize"})
    private Long fileSize;
}
