package com.echofeed.post.comment.manager;

/**
 * 单次评论审核提供方执行结果。
 *
 * @param provider     审核提供方标识（local / http 等）
 * @param decision     审核结论（pass / reject / error）
 * @param requestId    外部审核服务请求号
 * @param modelVersion 词库或模型版本号
 * @param reason       拒绝或错误原因码
 * @param latencyMs    单次审核耗时（毫秒）
 * @param timedOut     是否因超时结束
 */
public record CommentAuditResult(
        String provider,
        String decision,
        String requestId,
        String modelVersion,
        String reason,
        int latencyMs,
        boolean timedOut
) {

    public CommentAuditResult withProviderAndLatency(String resolvedProvider, int resolvedLatencyMs) {
        return new CommentAuditResult(
                resolvedProvider != null ? resolvedProvider : provider,
                decision != null ? decision : "error",
                requestId != null ? requestId : "",
                modelVersion != null ? modelVersion : "",
                reason != null ? reason : "",
                Math.max(resolvedLatencyMs, 0),
                timedOut
        );
    }

    public CommentAuditResult withReason(String newReason) {
        return new CommentAuditResult(
                provider,
                decision,
                requestId,
                modelVersion,
                newReason != null ? newReason : "",
                latencyMs,
                timedOut
        );
    }
}
