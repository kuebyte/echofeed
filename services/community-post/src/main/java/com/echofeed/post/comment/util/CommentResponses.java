package com.echofeed.post.comment.util;

import com.echofeed.api.post.response.CommentResponse;

import java.time.Instant;

/**
 * 评论统一响应信封构造工具（严格冻结对外成功提示文案 {@code "SUCCESS"} 与驼峰响应字段契约）。
 */
@SuppressWarnings({"deprecation", "removal"})
public final class CommentResponses {

    public static final String SUCCESS_MESSAGE = "SUCCESS";

    private CommentResponses() {
    }

    /**
     * 构造评论子域成功响应（{@code code=0, message="SUCCESS", serverTime=now}）。
     */
    public static <T> CommentResponse<T> ok(T data, String requestId) {
        String safeRequestId = (requestId != null && !requestId.isBlank()) ? requestId : null;
        return new CommentResponse<>(
                0,
                data,
                SUCCESS_MESSAGE,
                null,
                null,
                Instant.now().getEpochSecond(),
                safeRequestId,
                null
        );
    }

    /**
     * 构造评论子域错误或限流响应。
     */
    public static CommentResponse<Void> error(
            int code,
            String message,
            String reason,
            Integer retryAfterMs,
            String requestId
    ) {
        String safeRequestId = (requestId != null && !requestId.isBlank()) ? requestId : null;
        return new CommentResponse<>(
                code,
                null,
                message,
                reason,
                null,
                Instant.now().getEpochSecond(),
                safeRequestId,
                retryAfterMs
        );
    }
}
