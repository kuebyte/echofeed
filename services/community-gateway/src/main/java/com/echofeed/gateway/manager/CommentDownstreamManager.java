package com.echofeed.gateway.manager;

import com.echofeed.api.post.client.CommunityCommentFeignClient;
import com.echofeed.api.post.dto.comment.CommentCreatedDTO;
import com.echofeed.api.post.dto.comment.CommentDeletedDTO;
import com.echofeed.api.post.dto.comment.CommentLikedDTO;
import com.echofeed.api.post.dto.comment.CommentListResponse;
import com.echofeed.api.post.dto.comment.CommentLocateResultDTO;
import com.echofeed.api.post.dto.comment.CommentPageDTO;
import com.echofeed.api.post.dto.comment.CommentReadAllResultDTO;
import com.echofeed.api.post.dto.comment.CommentReadResultDTO;
import com.echofeed.api.post.dto.comment.CommentReminderPageDTO;
import com.echofeed.api.post.dto.comment.CommentSummaryRequest;
import com.echofeed.api.post.dto.comment.CommentSummaryResponse;
import com.echofeed.api.post.dto.comment.CommentUnreadCountDTO;
import com.echofeed.api.post.dto.comment.CreateCommentRequest;
import com.echofeed.api.post.dto.comment.DeleteCommentRequest;
import com.echofeed.api.post.dto.comment.EmptyCommentRequest;
import com.echofeed.api.post.dto.comment.LikeCommentRequest;
import com.echofeed.api.post.dto.comment.ListCommentsQuery;
import com.echofeed.api.post.dto.comment.ListRemindersQuery;
import com.echofeed.api.post.dto.comment.ListRepliesQuery;
import com.echofeed.api.post.dto.comment.LocateCommentQuery;
import com.echofeed.api.post.dto.comment.MarkRemindersReadRequest;
import com.echofeed.api.post.dto.common.CommentApiResponse;
import io.github.kuebyte.base.feign.exception.FeignDownstreamException;
import com.echofeed.gateway.constant.CommunityConstants;
import com.echofeed.gateway.exception.CommentGatewayException;
import com.echofeed.gateway.metrics.GatewayMetrics;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.function.Supplier;

/**
 * 评论与站内互动提醒下游管理器（基于声明式 OpenFeign {@link CommunityCommentFeignClient}）：
 * <ul>
 *     <li>强类型直接调用 11 个具名 OpenFeign 方法，彻底移除手写 HTTP 透传与流式 ID 改写器；</li>
 *     <li>统一记录 Prometheus 耗时与原因指标；</li>
 *     <li>严格校验下游响应信封不变式（成功必有 data、失败必无 data），GET 异常映射 {@code upstream_unavailable}，POST 异常映射场景化 {@code result_unknown}。</li>
 * </ul>
 */
@Slf4j
@Component
public class CommentDownstreamManager {

    public static final String MSG_CREATE_DISCOVER_UNKNOWN = "请求结果待确认，请保留原请求号与原参数确认发布结果";
    public static final String MSG_CREATE_FEATURED_UNKNOWN = "请求结果待确认，请刷新评论列表与评论机会状态";
    public static final String MSG_READ_ALL_UNKNOWN = "请求结果待确认，请刷新消息列表和未读数后再决定是否全部已读";

    private final CommunityCommentFeignClient commentFeignClient;
    private final GatewayMetrics metrics;

    @Autowired
    public CommentDownstreamManager(
            @Lazy ObjectProvider<CommunityCommentFeignClient> commentFeignClientProvider,
            ObjectProvider<GatewayMetrics> metricsProvider
    ) {
        this(
                commentFeignClientProvider != null ? commentFeignClientProvider.getIfAvailable() : null,
                metricsProvider != null ? metricsProvider.getIfAvailable(GatewayMetrics::noop) : GatewayMetrics.noop()
        );
    }

    public CommentDownstreamManager(
            CommunityCommentFeignClient commentFeignClient,
            GatewayMetrics metrics
    ) {
        this.commentFeignClient = commentFeignClient;
        this.metrics = metrics != null ? metrics : GatewayMetrics.noop();
    }

    public CommentApiResponse<CommentCreatedDTO> createComment(String scene, CreateCommentRequest request) {
        String unknownMsg = CommunityConstants.SCENE_FEATURED.equals(scene)
                ? MSG_CREATE_FEATURED_UNKNOWN
                : MSG_CREATE_DISCOVER_UNKNOWN;
        return execute("createComment", true, unknownMsg, () -> commentFeignClient.createComment(scene, request));
    }

    public CommentApiResponse<CommentListResponse> listComments(ListCommentsQuery query) {
        return execute("listComments", false, null, () -> commentFeignClient.listComments(query));
    }

    public CommentApiResponse<CommentPageDTO> listReplies(ListRepliesQuery query) {
        return execute("listReplies", false, null, () -> commentFeignClient.listReplies(query));
    }

    public CommentApiResponse<CommentLikedDTO> likeComment(String scene, LikeCommentRequest request) {
        return execute("likeComment", true, CommentGatewayException.DEFAULT_RESULT_UNKNOWN_MESSAGE,
                () -> commentFeignClient.likeComment(scene, request));
    }

    public CommentApiResponse<CommentLocateResultDTO> locateComment(LocateCommentQuery query) {
        return execute("locateComment", false, null, () -> commentFeignClient.locateComment(query));
    }

    public CommentApiResponse<CommentSummaryResponse> getCommentSummary(String scene, CommentSummaryRequest request) {
        return execute("getCommentSummary", true, CommentGatewayException.DEFAULT_RESULT_UNKNOWN_MESSAGE,
                () -> commentFeignClient.getCommentSummary(scene, request));
    }

    public CommentApiResponse<CommentDeletedDTO> deleteComment(String scene, DeleteCommentRequest request) {
        return execute("deleteComment", true, CommentGatewayException.DEFAULT_RESULT_UNKNOWN_MESSAGE,
                () -> commentFeignClient.deleteComment(scene, request));
    }

    public CommentApiResponse<CommentReminderPageDTO> listInteractionReminders(ListRemindersQuery query) {
        return execute("listInteractionReminders", false, null,
                () -> commentFeignClient.listInteractionReminders(query));
    }

    public CommentApiResponse<CommentUnreadCountDTO> getUnreadReminderCount(String scene) {
        return execute("getUnreadReminderCount", false, null,
                () -> commentFeignClient.getUnreadReminderCount(scene));
    }

    public CommentApiResponse<CommentReadResultDTO> markRemindersRead(String scene, MarkRemindersReadRequest request) {
        return execute("markRemindersRead", true, CommentGatewayException.DEFAULT_RESULT_UNKNOWN_MESSAGE,
                () -> commentFeignClient.markRemindersRead(scene, request));
    }

    public CommentApiResponse<CommentReadAllResultDTO> markAllRemindersRead(String scene, EmptyCommentRequest request) {
        return execute("markAllRemindersRead", true, MSG_READ_ALL_UNKNOWN,
                () -> commentFeignClient.markAllRemindersRead(scene, request));
    }

    private <T> CommentApiResponse<T> execute(
            String opName,
            boolean writeOperation,
            String resultUnknownMessage,
            Supplier<CommentApiResponse<T>> invocation
    ) {
        Instant startedAt = Instant.now();
        String metricReason = "unknown";
        String failureReason = writeOperation ? "result_unknown" : "upstream_unavailable";
        try {
            if (commentFeignClient == null) {
                metricReason = "configuration_unavailable";
                throw CommentGatewayException.ofReason("configuration_unavailable");
            }
            CommentApiResponse<T> resp = invocation.get();
            if (resp == null || resp.getMessage() == null) {
                log.warn("comment_proxy 上游返回空信封或缺失 message op={}", opName);
                metricReason = failureReason;
                throw buildTransportFailure(writeOperation, resultUnknownMessage);
            }
            boolean dataMissing = resp.getData() == null;
            if ((resp.getCode() == 0 && dataMissing) || (resp.getCode() != 0 && !dataMissing)) {
                log.warn("comment_proxy 上游信封结构非法 op={} code={} data_null={}", opName, resp.getCode(), dataMissing);
                metricReason = failureReason;
                throw buildTransportFailure(writeOperation, resultUnknownMessage);
            }
            metricReason = resp.getCode() == 0
                    ? "success"
                    : (resp.getReason() != null && !resp.getReason().isBlank() ? resp.getReason() : "error");
            return resp;
        } catch (CommentGatewayException ex) {
            metricReason = ex.getReason() != null ? ex.getReason() : "error";
            throw ex;
        } catch (FeignDownstreamException ex) {
            if (ex.isClientError()) {
                int status = ex.getDownstreamStatus();
                int code = ex.getCode() != 0 ? ex.getCode() : status;
                String reason = ex.getReason();
                Integer retryAfterMs = ex.getRetryAfterMs() != null ? ex.getRetryAfterMs().intValue() : null;
                metricReason = (reason != null && !reason.isBlank()) ? reason : "error";
                throw new CommentGatewayException(status, code, reason, ex.getMessage(), null, retryAfterMs);
            }
            metricReason = failureReason;
            log.warn("comment_proxy 上游 HTTP 5xx op={} status={}", opName, ex.getDownstreamStatus());
            throw buildTransportFailure(writeOperation, resultUnknownMessage);
        } catch (Exception ex) {
            metricReason = failureReason;
            log.warn("comment_proxy 上游调用异常 op={} error_type={}", opName, ex.getClass().getSimpleName());
            throw buildTransportFailure(writeOperation, resultUnknownMessage);
        } finally {
            metrics.recordCommentProxy(Duration.between(startedAt, Instant.now()), metricReason);
        }
    }

    private static CommentGatewayException buildTransportFailure(boolean writeOperation, String resultUnknownMessage) {
        return writeOperation
                ? CommentGatewayException.resultUnknown(resultUnknownMessage)
                : CommentGatewayException.upstreamUnavailable();
    }
}
