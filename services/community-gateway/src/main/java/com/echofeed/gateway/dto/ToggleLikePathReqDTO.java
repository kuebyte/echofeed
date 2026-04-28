package com.echofeed.gateway.dto;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.Data;

/**
 * 帖子点赞 REST 别名路由请求体（对应 {@code POST /api/v1/community/posts/{id}/like}，post_id 与 action 均可缺省）。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class ToggleLikePathReqDTO {

    /**
     * 可选目标帖子主键 ID（缺省时自动取路径参数 {id}）
     */
    @Positive(message = "参数错误：post_id 非法")
    @JsonProperty("post_id")
    @JsonStringId
    private Long postId;

    /**
     * 可选点赞动作（缺省默认 like）
     */
    @Pattern(regexp = "^(like|unlike)?$", message = "参数错误：action 仅支持 like 或 unlike")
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
