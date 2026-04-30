package com.echofeed.gateway.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;

import java.time.Instant;
import java.util.Collections;
import java.util.Map;

/**
 * 社区网关对外统一响应信封（含 status/code/message/server_time/data/reason/request_id）。
 *
 * @param <T> 响应载荷类型
 */
@Data
@AllArgsConstructor
public class GatewayResponse<T> {

    /**
     * 网关业务状态（成功 200，客户端错误 400，系统异常 500）
     */
    private int status;

    /**
     * 细粒度业务码（0 表示成功）
     */
    private int code;

    /**
     * 人类可读消息
     */
    private String message;

    /**
     * 服务端当前 Unix 秒级时间戳
     */
    @JsonProperty("server_time")
    private long serverTime;

    /**
     * 业务载荷对象
     */
    private T data;

    /**
     * 机器可读的错误原因标识（如 invalid_params，正常响应省略）
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String reason;

    /**
     * 链路请求标识（来源 X-Request-Id，为空时省略）
     */
    @JsonProperty("request_id")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String requestId;

    public GatewayResponse() {
        this.status = 200;
        this.code = 0;
        this.message = "ok";
        this.serverTime = Instant.now().getEpochSecond();
    }

    /**
     * 构造网关成功响应。
     */
    public static <T> GatewayResponse<T> ok(T data) {
        return ok(data, null);
    }

    /**
     * 构造携带 requestId 的网关成功响应。
     */
    public static <T> GatewayResponse<T> ok(T data, String requestId) {
        return new GatewayResponse<>(
                200,
                0,
                "ok",
                Instant.now().getEpochSecond(),
                data,
                null,
                normalize(requestId)
        );
    }

    /**
     * 构造空对象载荷的网关成功响应（data 为空对象 {}）。
     */
    public static GatewayResponse<Map<String, Object>> okEmpty(String requestId) {
        return new GatewayResponse<>(
                200,
                0,
                "ok",
                Instant.now().getEpochSecond(),
                Collections.emptyMap(),
                null,
                normalize(requestId)
        );
    }

    /**
     * 构造网关业务失败响应（status=400）。
     */
    public static GatewayResponse<Void> error(int code, String message) {
        return error(400, code, message, null, null);
    }

    /**
     * 构造携带机器可读 reason 的网关失败响应（status=400）。
     */
    public static GatewayResponse<Void> error(int code, String message, String reason) {
        return error(400, code, message, reason, null);
    }

    /**
     * 构造完整自定义的网关失败响应。
     */
    public static GatewayResponse<Void> error(
            int status,
            int code,
            String message,
            String reason,
            String requestId
    ) {
        return error(status, code, message, null, reason, requestId, Instant.now().getEpochSecond());
    }

    /**
     * 构造带业务载荷与自定义服务端时间的网关失败响应（用于频道准入门禁等场景）。
     */
    public static <T> GatewayResponse<T> error(
            int status,
            int code,
            String message,
            T data,
            String reason,
            String requestId,
            long serverTime
    ) {
        return new GatewayResponse<>(
                status,
                code,
                message,
                serverTime,
                data,
                normalize(reason),
                normalize(requestId)
        );
    }

    /**
     * 构造网关系统异常响应（status=500）。
     */
    public static GatewayResponse<Void> systemError(int code, String message, String requestId) {
        return error(500, code, message, null, "internal_error", requestId, Instant.now().getEpochSecond());
    }

    private static String normalize(String value) {
        return (value != null && !value.isBlank()) ? value.trim() : null;
    }
}
