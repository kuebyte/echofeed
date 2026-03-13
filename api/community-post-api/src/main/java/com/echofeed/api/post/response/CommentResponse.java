package com.echofeed.api.post.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * 评论与互动提醒接口对外兼容响应信封（采用驼峰扩展字段 serverTime/requestId/retryAfterMs）。
 *
 * @param <T> 响应载荷类型
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CommentResponse<T> {

    /**
     * 业务码（0 表示成功）
     */
    private int code;

    /**
     * 业务载荷
     */
    private T data;

    /**
     * 提示消息
     */
    private String message;

    /**
     * 机器可读错误原因（成功时省略）
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String reason;

    /**
     * 可选状态字段（兼容网关透传）
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Integer status;

    /**
     * 服务端 Unix 秒级时间戳
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Long serverTime;

    /**
     * 请求追踪 ID
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String requestId;

    /**
     * 触发限流时建议客户端退避重试的毫秒数
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Integer retryAfterMs;

    /**
     * 构造评论接口成功响应。
     */
    public static <T> CommentResponse<T> ok(T data) {
        return ok(data, null);
    }

    /**
     * 构造携带 requestId 的评论接口成功响应。
     */
    public static <T> CommentResponse<T> ok(T data, String requestId) {
        return new CommentResponse<>(0, data, "ok", null, null, Instant.now().getEpochSecond(), requestId, null);
    }

    /**
     * 构造评论接口错误响应。
     */
    public static <T> CommentResponse<T> error(int code, String message, String reason, String requestId) {
        return new CommentResponse<>(code, null, message, reason, null, Instant.now().getEpochSecond(), requestId, null);
    }

    /**
     * 构造评论接口限流响应，附带建议重试退避毫秒数。
     */
    public static <T> CommentResponse<T> rateLimited(
            int code,
            String message,
            String reason,
            int retryAfterMs,
            String requestId
    ) {
        return new CommentResponse<>(
                code,
                null,
                message,
                reason,
                null,
                Instant.now().getEpochSecond(),
                requestId,
                Math.max(retryAfterMs, 0)
        );
    }
}
