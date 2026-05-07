package com.echofeed.gateway.controller;

import io.github.kuebyte.base.core.trace.TraceContext;
import com.echofeed.gateway.constant.CommunityConstants;
import com.echofeed.gateway.vo.GatewayResponse;
import org.springframework.http.ResponseEntity;

/**
 * 网关控制器响应构造方法（统一从 {@link TraceContext#currentRequestId()} 提取链路标识，零 Servlet 耦合）。
 */
public final class GatewayResponses {

    private GatewayResponses() {
    }

    /**
     * 构造标准网关成功响应。
     */
    public static <T> ResponseEntity<GatewayResponse<T>> ok(T data) {
        return ResponseEntity.ok(GatewayResponse.ok(data, TraceContext.currentRequestId()));
    }

    /**
     * 构造标准网关业务失败响应（HTTP 200，信封内 status=400，code=业务码）。
     */
    public static ResponseEntity<GatewayResponse<Void>> errorWithReason(int code, String message, String reason) {
        return ResponseEntity.ok(GatewayResponse.error(
                CommunityConstants.CODE_BAD_REQUEST,
                code,
                message,
                reason,
                TraceContext.currentRequestId()
        ));
    }

    /**
     * 判断请求路径是否属于评论或站内互动提醒域（用于脱敏日志与 CommentResponse 错误信封路由）。
     */
    public static boolean isCommentRequestPath(String path) {
        if (path == null) {
            return false;
        }
        return "/api/v1/community/comments".equals(path)
                || path.startsWith("/api/v1/community/comments/")
                || "/api/v1/community/interaction-reminders".equals(path)
                || path.startsWith("/api/v1/community/interaction-reminders/");
    }
}
