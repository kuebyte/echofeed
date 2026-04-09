package com.echofeed.post.dto.post;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.Min;
import lombok.Data;

/**
 * 全量已发布帖子 ID 拉取请求 DTO。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class PostListAllReqDTO {

    @Min(value = 1, message = "limit 必须为正整数")
    private int limit = 1000;
}
