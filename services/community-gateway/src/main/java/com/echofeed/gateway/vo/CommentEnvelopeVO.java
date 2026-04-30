package com.echofeed.gateway.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * 评论与互动提醒网关对外兼容错误响应信封（严格保留 camelCase 字段名与混合 HTTP 状态码契约）。
 *
 * @param <T> 响应载荷类型
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CommentEnvelopeVO<T> {

    private int code;

    private T data;

    private String message;

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String reason;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Integer status;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Long serverTime;

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String requestId;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Integer retryAfterMs;

    /**
     * 构造评论域兼容错误信封。
     */
    public static CommentEnvelopeVO<Void> error(
            int code,
            String message,
            String reason,
            String requestId,
            Integer retryAfterMs
    ) {
        String normalizedReason = (reason != null && !reason.isBlank()) ? reason.trim() : null;
        String normalizedRequestId = (requestId != null && !requestId.isBlank()) ? requestId.trim() : null;
        return new CommentEnvelopeVO<>(
                code,
                null,
                message,
                normalizedReason,
                null,
                Instant.now().getEpochSecond(),
                normalizedRequestId,
                retryAfterMs
        );
    }
}
