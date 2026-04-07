package com.echofeed.post.common;

import com.echofeed.post.enums.PostErrorCode;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * community-post 标准接口响应信封（严格保留既有 JSON 字段与成功码 0 契约）。
 *
 * @param <T> 载荷类型
 */
@Data
@NoArgsConstructor
public class PostResponse<T> {

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String reason;

    private int code;

    private String message;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private T data;

    public PostResponse(int code, String message, T data, String reason) {
        this.code = code;
        this.message = message != null ? message : "";
        this.data = data;
        this.reason = reason;
    }

    public static <T> PostResponse<T> ok(T data) {
        return new PostResponse<>(PostErrorCode.SUCCESS.getCode(), "", data, null);
    }

    public static PostResponse<Void> ok() {
        return new PostResponse<>(PostErrorCode.SUCCESS.getCode(), "", null, null);
    }

    public static <T> PostResponse<T> error(int code, String message) {
        return new PostResponse<>(code, message, null, null);
    }

    public static <T> PostResponse<T> error(int code, String message, String reason) {
        return new PostResponse<>(code, message, null, reason);
    }
}
