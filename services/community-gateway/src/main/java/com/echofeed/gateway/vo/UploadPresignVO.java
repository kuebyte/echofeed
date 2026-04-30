package com.echofeed.gateway.vo;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Map;

/**
 * MinIO/S3 浏览器直传预签名响应视图（对应 {@code POST /api/v1/upload/universal-presigned-url}）。
 */
public record UploadPresignVO(
        @JsonProperty("upload_url") String uploadUrl,
        @JsonProperty("method") String method,
        @JsonProperty("object_key") String objectKey,
        @JsonProperty("public_url") String publicUrl,
        @JsonProperty("headers") Map<String, String> headers,
        @JsonProperty("expire_at") long expireAt
) {
}
