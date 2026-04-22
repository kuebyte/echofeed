package com.echofeed.post.comment.manager;

import com.echofeed.post.config.CommunityPostProperties;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.io.InputStream;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.time.Instant;

/**
 * 外部三方 HTTP 评论审核提供方（基于 Spring 6 配置化 {@link RestClient}）：
 * <ul>
 *     <li>对接外部三方审核网关（非 Nacos 内部服务），每次调用动态读取配置支持热刷新；</li>
 *     <li>严格禁止自动跟随 HTTP 重定向（{@code Redirect.NEVER}），防止审核 API Key 随 302 泄露；</li>
 *     <li>限制单次响应体最大 64 KiB，并按强类型 DTO 严格解析 {@code decision/reason/request_id/model_version}；</li>
 *     <li>失败或超时均输出脱敏告警日志（绝不打印评论正文），且将网络超时准确映射为 {@code audit_timeout}。</li>
 * </ul>
 */
@Slf4j
@Component
public class HttpCommentAuditProvider implements CommentAuditProvider {

    public static final String PROVIDER_NAME = "http";
    private static final int MAX_RESPONSE_BYTES = 65_536;
    private static final int MAX_REQUEST_ID_LEN = 256;
    private static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(2);

    private final CommunityPostProperties properties;
    private final ObjectMapper objectMapper;
    private final String fixedEndpoint;
    private final String fixedApiKey;
    private final Duration fixedTimeout;
    private final HttpClient baseHttpClient;

    @Autowired
    public HttpCommentAuditProvider(CommunityPostProperties properties, ObjectMapper objectMapper) {
        this.properties = properties != null ? properties : new CommunityPostProperties();
        this.objectMapper = objectMapper != null ? objectMapper : new ObjectMapper();
        this.fixedEndpoint = null;
        this.fixedApiKey = null;
        this.fixedTimeout = null;
        this.baseHttpClient = buildNoRedirectHttpClient(resolveConfiguredTimeout());
    }

    /**
     * 供单元测试构造固定端点与超时的外部审核客户端。
     */
    public HttpCommentAuditProvider(String endpoint, String apiKey, Duration timeout, ObjectMapper objectMapper) {
        this.properties = null;
        this.objectMapper = objectMapper != null ? objectMapper : new ObjectMapper();
        this.fixedEndpoint = endpoint != null ? endpoint.trim() : "";
        this.fixedApiKey = apiKey != null ? apiKey.trim() : "";
        this.fixedTimeout = (timeout != null && !timeout.isNegative() && !timeout.isZero())
                ? timeout
                : DEFAULT_TIMEOUT;
        this.baseHttpClient = buildNoRedirectHttpClient(this.fixedTimeout);
    }

    @Override
    public CommentAuditResult check(String content, Instant deadline) {
        String endpoint = resolveEndpoint();
        String apiKey = resolveApiKey();
        if (endpoint.isEmpty() || apiKey.isEmpty()) {
            log.warn("外部评论审核未配置有效 endpoint 或 apiKey，已按 provider_unavailable 处理");
            return unavailableResult();
        }

        Duration effectiveTimeout = resolveConfiguredTimeout();
        if (deadline != null) {
            Duration remaining = Duration.between(Instant.now(), deadline);
            if (remaining.isNegative() || remaining.isZero()) {
                return new CommentAuditResult(PROVIDER_NAME, "error", "", "", "audit_timeout", 0, true);
            }
            if (remaining.compareTo(effectiveTimeout) < 0) {
                effectiveTimeout = remaining;
            }
        }

        try {
            JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(baseHttpClient);
            requestFactory.setReadTimeout(effectiveTimeout);

            RestClient client = RestClient.builder()
                    .requestFactory(requestFactory)
                    .build();

            AuditHttpRequest payload = new AuditHttpRequest(content != null ? content : "");
            return client.post()
                    .uri(URI.create(endpoint))
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                    .body(payload)
                    .exchange((req, res) -> {
                        int statusCode = res.getStatusCode().value();
                        if (statusCode != 200) {
                            log.warn("外部评论审核返回非 200 状态码 status={}", statusCode);
                            return unavailableResult();
                        }
                        byte[] body = readLimited(res.getBody());
                        if (body == null) {
                            log.warn("外部评论审核响应体超过 {} 字节上限", MAX_RESPONSE_BYTES);
                            return unavailableResult();
                        }
                        return parseResponse(body);
                    });
        } catch (Exception ex) {
            if (isInterrupted(ex)) {
                Thread.currentThread().interrupt();
                return new CommentAuditResult(PROVIDER_NAME, "error", "", "", "request_cancelled", 0, false);
            }
            if (isTimeout(ex)) {
                log.warn("外部评论审核调用超时 timeoutMs={}: {}", effectiveTimeout.toMillis(), ex.getMessage());
                return new CommentAuditResult(PROVIDER_NAME, "error", "", "", "audit_timeout", 0, true);
            }
            log.warn("外部评论审核调用失败: {}", ex.getMessage());
            return unavailableResult();
        }
    }

    CommentAuditResult parseResponse(byte[] body) {
        CommentAuditResult invalid = new CommentAuditResult(
                PROVIDER_NAME, "error", "", "", "invalid_response", 0, false);
        try {
            AuditHttpResponse parsed = objectMapper.readValue(body, AuditHttpResponse.class);
            if (parsed == null) {
                return invalid;
            }
            String decision = safeText(parsed.decision());
            String reason = safeText(parsed.reason());
            String requestId = safeText(parsed.requestId());
            String modelVersion = safeText(parsed.modelVersion());
            if (requestId.length() > MAX_REQUEST_ID_LEN) {
                return invalid;
            }
            if ("pass".equals(decision)) {
                return new CommentAuditResult(PROVIDER_NAME, "pass", requestId, modelVersion, "", 0, false);
            }
            if ("reject".equals(decision)) {
                String resolvedReason = reason.isEmpty() ? "content_rejected" : reason;
                return new CommentAuditResult(PROVIDER_NAME, "reject", requestId, modelVersion, resolvedReason, 0, false);
            }
            return invalid;
        } catch (Exception ex) {
            log.warn("外部评论审核响应 JSON 解析失败: {}", ex.getMessage());
            return invalid;
        }
    }

    private String resolveEndpoint() {
        if (fixedEndpoint != null) {
            return fixedEndpoint;
        }
        CommunityPostProperties.HttpAuditConfig cfg = httpConfig();
        return cfg.getEndpoint() != null ? cfg.getEndpoint().trim() : "";
    }

    private String resolveApiKey() {
        if (fixedApiKey != null) {
            return fixedApiKey;
        }
        CommunityPostProperties.HttpAuditConfig cfg = httpConfig();
        return cfg.getApiKey() != null ? cfg.getApiKey().trim() : "";
    }

    private Duration resolveConfiguredTimeout() {
        if (fixedTimeout != null) {
            return fixedTimeout;
        }
        long timeoutMs = httpConfig().getTimeoutMs();
        return timeoutMs > 0L ? Duration.ofMillis(timeoutMs) : DEFAULT_TIMEOUT;
    }

    private CommunityPostProperties.HttpAuditConfig httpConfig() {
        if (properties != null
                && properties.getComments() != null
                && properties.getComments().getAudit() != null
                && properties.getComments().getAudit().getHttp() != null) {
            return properties.getComments().getAudit().getHttp();
        }
        return new CommunityPostProperties.HttpAuditConfig();
    }

    private static HttpClient buildNoRedirectHttpClient(Duration connectTimeout) {
        return HttpClient.newBuilder()
                .connectTimeout(connectTimeout != null ? connectTimeout : DEFAULT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    private static byte[] readLimited(InputStream in) throws IOException {
        if (in == null) {
            return new byte[0];
        }
        byte[] bytes = in.readNBytes(MAX_RESPONSE_BYTES + 1);
        if (bytes.length > MAX_RESPONSE_BYTES) {
            return null;
        }
        return bytes;
    }

    private static boolean isTimeout(Throwable ex) {
        Throwable cursor = ex;
        while (cursor != null) {
            if (cursor instanceof HttpTimeoutException || cursor instanceof SocketTimeoutException) {
                return true;
            }
            String msg = cursor.getMessage();
            if (msg != null && msg.toLowerCase().contains("timed out")) {
                return true;
            }
            cursor = cursor.getCause();
        }
        return false;
    }

    private static boolean isInterrupted(Throwable ex) {
        Throwable cursor = ex;
        while (cursor != null) {
            if (cursor instanceof InterruptedException) {
                return true;
            }
            cursor = cursor.getCause();
        }
        return false;
    }

    private static CommentAuditResult unavailableResult() {
        return new CommentAuditResult(PROVIDER_NAME, "error", "", "", "provider_unavailable", 0, false);
    }

    private static String safeText(String s) {
        return s != null ? s : "";
    }

    /**
     * 外部审核 HTTP 请求载荷 DTO。
     */
    public record AuditHttpRequest(@JsonProperty("content") String content) {
    }

    /**
     * 外部审核 HTTP 响应载荷 DTO。
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AuditHttpResponse(
            @JsonProperty("decision") String decision,
            @JsonProperty("reason") String reason,
            @JsonProperty("request_id") String requestId,
            @JsonProperty("model_version") String modelVersion
    ) {
    }
}
