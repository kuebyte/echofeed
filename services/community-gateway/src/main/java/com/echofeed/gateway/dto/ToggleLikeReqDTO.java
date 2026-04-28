package com.echofeed.gateway.dto;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.Data;

/**
 * 帖子点赞/取消点赞主路由请求体（对应 {@code POST /api/v1/community/posts/like}）。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class ToggleLikeReqDTO {

    /**
     * 目标帖子主键 ID（兼容 JSON 字符串与数字 64 位 ID）
     */
    @NotNull(message = "参数错误：post_id 必填")
    @Positive(message = "参数错误：post_id 非法")
    @JsonProperty("post_id")
    @JsonStringId
    private Long postId;

    /**
     * 点赞动作（仅支持 like 或 unlike）
     */
    @NotBlank(message = "参数错误：action 必填")
    @Pattern(regexp = "^(like|unlike)$", message = "参数错误：action 仅支持 like 或 unlike")
    @JsonProperty("action")
    private String action;

    /**
     * 可选操作用户 ID（传入时须与当前登录用户一致）
     */
    @PositiveOrZero(message = "参数错误：user_id 与登录用户不一致")
    @JsonProperty("user_id")
    @JsonStringId
    private Long userId;

    /**
     * 可选场景兜底字段（Query 参数 scene 优先）
     */
    @JsonProperty("scene")
    private String scene;
}
