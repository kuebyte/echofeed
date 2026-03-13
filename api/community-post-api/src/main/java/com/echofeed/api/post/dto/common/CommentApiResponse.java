package com.echofeed.api.post.dto.common;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 评论与站内互动提醒专用响应信封（对齐 {@code InternalCommentController} 的驼峰扩展协议字段）。
 *
 * @param <T> 响应业务载荷类型
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class CommentApiResponse<T> {

    /**
     * 业务状态码（0 表示成功）
     */
    @JsonProperty("code")
    private int code;

    /**
     * 响应业务载荷
     */
    @JsonProperty("data")
    private T data;

    /**
     * 提示消息
     */
    @JsonProperty("message")
    private String message;

    /**
     * 机器可读错误原因（成功时省略）
     */
    @JsonProperty("reason")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String reason;

    /**
     * 可选状态字段（兼容网关透传）
     */
    @JsonProperty("status")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Integer status;

    /**
     * 服务端 Unix 秒级时间戳
     */
    @JsonProperty("serverTime")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Long serverTime;

    /**
     * 请求追踪 ID
     */
    @JsonProperty("requestId")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String requestId;

    /**
     * 触发限流时建议客户端退避重试的毫秒数
     */
    @JsonProperty("retryAfterMs")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Integer retryAfterMs;

    /**
     * 判断当前评论响应是否为业务成功。
     */
    @JsonIgnore
    public boolean isSuccess() {
        return this.code == 0;
    }
}
