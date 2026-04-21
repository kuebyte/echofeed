package com.echofeed.post.comment.exception;

/**
 * 评论请求体字节流超出配置上限（默认 64 KiB）时由前置限流过滤器抛出的内部受控异常，
 * 统一由 {@link CommentControllerAdvice} 映射为业务码 413 {@code request_too_large}。
 */
public class CommentRequestTooLargeException extends RuntimeException {

    public CommentRequestTooLargeException(long maxBytes) {
        super("评论请求体大小超出上限: " + maxBytes + " bytes");
    }
}
