package com.echofeed.collector.vo;

import com.echofeed.collector.enums.CollectorErrorCode;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.http.HttpStatus;

import java.time.Instant;
import java.util.Objects;

/**
 * 对外埋点上报（{@code /api/v1/events/*}）兼容响应信封 VO：
 * 始终输出 {@code status / code / message / detail / response_time / data} 六个顶层字段，不省略 null 字段。
 *
 * @param <T> 强类型业务载荷
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.ALWAYS)
public class CollectorResponse<T> {

    @JsonProperty("status")
    private int status;

    @JsonProperty("code")
    private int code;

    @JsonProperty("message")
    private String message;

    @JsonProperty("detail")
    private Object detail;

    @JsonProperty("response_time")
    private long responseTime;

    @JsonProperty("data")
    private T data;

    /**
     * 构造空数据成功响应（类型安全地将 {@code data} 输出为空 JSON 对象 {@code {}}）。
     */
    public static CollectorResponse<EmptyPayloadVO> success() {
        return new CollectorResponse<>(
                HttpStatus.OK.value(),
                CollectorErrorCode.OK.getCode(),
                CollectorErrorCode.OK.getMessage(),
                null,
                Instant.now().getEpochSecond(),
                EmptyPayloadVO.INSTANCE
        );
    }

    /**
     * 构造携带强类型业务数据的成功响应。
     */
    public static <T> CollectorResponse<T> success(T data) {
        Objects.requireNonNull(data, "data 不能为空，空载荷成功响应请调用 CollectorResponse.success()");
        return new CollectorResponse<>(
                HttpStatus.OK.value(),
                CollectorErrorCode.OK.getCode(),
                CollectorErrorCode.OK.getMessage(),
                null,
                Instant.now().getEpochSecond(),
                data
        );
    }

    /**
     * 构造业务错误响应体（HTTP 状态码 200，body.status 固定为 400）。
     */
    public static CollectorResponse<Void> businessError(CollectorErrorCode errorCode) {
        CollectorErrorCode resolved = errorCode != null ? errorCode : CollectorErrorCode.ERR_SERVER;
        return businessError(resolved.getCode(), resolved.getMessage(), null);
    }

    /**
     * 构造指定业务码与提示文案的业务错误响应体（HTTP 状态码 200，body.status 固定为 400）。
     */
    public static CollectorResponse<Void> businessError(int code, String message, Object detail) {
        return new CollectorResponse<>(
                HttpStatus.BAD_REQUEST.value(),
                code,
                message != null ? message : CollectorErrorCode.ERR_REQUEST.getMessage(),
                detail,
                Instant.now().getEpochSecond(),
                null
        );
    }

    /**
     * 构造显式 HTTP 状态码的错误响应体（如 401 鉴权失败、413 超大包、429 频控限流、500 服务内部异常）。
     */
    public static CollectorResponse<Void> statusError(int httpStatus, CollectorErrorCode errorCode) {
        CollectorErrorCode resolved = errorCode != null ? errorCode : CollectorErrorCode.ERR_SERVER;
        return statusError(httpStatus, resolved.getCode(), resolved.getMessage(), null);
    }

    /**
     * 构造指定状态码、业务码与提示文案的错误响应体。
     */
    public static CollectorResponse<Void> statusError(int httpStatus, int code, String message, Object detail) {
        return new CollectorResponse<>(
                httpStatus,
                code,
                message != null ? message : CollectorErrorCode.ERR_SERVER.getMessage(),
                detail,
                Instant.now().getEpochSecond(),
                null
        );
    }
}
