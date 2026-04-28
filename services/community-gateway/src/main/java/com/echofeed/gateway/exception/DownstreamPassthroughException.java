package com.echofeed.gateway.exception;

import io.github.kuebyte.base.core.exception.BusinessException;

/**
 * 下游 4xx 精确透传异常（保留 community-post 原始 HTTP 状态码、业务码、提示语与机器可读 reason，
 * 例如贡献榜 {@code 403 space_detail_forbidden} 或 C 端帖子 CRUD 400/403/404/409）。
 */
public class DownstreamPassthroughException extends BusinessException {

    public DownstreamPassthroughException(int httpStatus, int code, String message, String reason) {
        super(httpStatus, code, message, reason);
    }
}
