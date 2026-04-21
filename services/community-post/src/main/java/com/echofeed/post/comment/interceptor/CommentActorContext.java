package com.echofeed.post.comment.interceptor;

import com.echofeed.post.comment.constant.CommentConstants;
import com.echofeed.post.comment.dto.CommentActor;
import com.echofeed.post.comment.enums.CommentErrorCode;
import com.echofeed.post.comment.enums.CommentOperationType;
import lombok.Data;

import java.time.Instant;

/**
 * 评论单次请求上下文持有器（由 {@link CommentAuthInterceptor} 写入并在 {@code afterCompletion} / Filter 中清理）。
 */
public final class CommentActorContext {

    private static final ThreadLocal<RequestState> HOLDER = new ThreadLocal<>();

    private CommentActorContext() {
    }

    public static void set(RequestState state) {
        if (state == null) {
            HOLDER.remove();
        } else {
            HOLDER.set(state);
        }
    }

    public static RequestState get() {
        return HOLDER.get();
    }

    public static CommentActor requireActor() {
        RequestState state = HOLDER.get();
        if (state == null || state.getActor() == null) {
            throw CommentErrorCode.UNAUTHENTICATED.toException();
        }
        return state.getActor();
    }

    public static String currentScene() {
        RequestState state = HOLDER.get();
        if (state == null || state.getScene() == null || state.getScene().isBlank()) {
            return CommentConstants.SCENE_DISCOVER;
        }
        return state.getScene();
    }

    public static String currentRequestId() {
        RequestState state = HOLDER.get();
        return state != null ? state.getRequestId() : null;
    }

    public static Instant currentDeadline() {
        RequestState state = HOLDER.get();
        return state != null ? state.getDeadline() : null;
    }

    public static CommentOperationType currentOperation() {
        RequestState state = HOLDER.get();
        return state != null ? state.getOperation() : null;
    }

    public static void clear() {
        HOLDER.remove();
    }

    /**
     * 单次评论请求运行态元数据（用于拦截器、Controller、异常通知与指标埋点协同）。
     */
    @Data
    public static final class RequestState {
        private CommentOperationType operation;
        private String scene;
        private String requestId;
        private long startNanos;
        private Instant deadline;
        private CommentActor actor;
        private boolean preHandleCompleted;
        private boolean metricRecorded;
    }
}
