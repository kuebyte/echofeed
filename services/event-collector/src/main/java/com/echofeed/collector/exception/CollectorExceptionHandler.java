package com.echofeed.collector.exception;

import com.echofeed.collector.controller.EventCollectorController;
import com.echofeed.collector.enums.CollectorErrorCode;
import com.echofeed.collector.interceptor.RequestBodySizeLimitFilter;
import com.echofeed.collector.vo.CollectorResponse;
import io.github.kuebyte.base.core.exception.BusinessException;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * 对外埋点上报控制器专属异常处理器（仅作用于 {@link EventCollectorController}）：
 * <ul>
 *     <li>保留对外 {@code /api/v1/events/*} 历史兼容信封 {@link CollectorResponse}；</li>
 *     <li>严格区分业务参数错误（HTTP 200 + {@code status=400}）、显式状态码错误（401/413/429）与真实内部异常（HTTP 500 + {@code status=500}）；</li>
 *     <li>内部监控接口 {@code /internal/v1/events/frequency/*} 与其余全局异常统一交由 {@code base-core-starter} 的 {@code GlobalExceptionHandler} 输出标准 {@code ApiResponse}。</li>
 * </ul>
 */
@Slf4j
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(assignableTypes = EventCollectorController.class)
public class CollectorExceptionHandler {

    /**
     * 处理结构化业务异常：HTTP 200 语义错误走业务兼容信封，其余 4xx/5xx 按真实 HTTP 状态码返回。
     */
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<CollectorResponse<Void>> handleBusinessException(BusinessException ex) {
        if (ex.getHttpStatus() == HttpStatus.OK.value()) {
            return ResponseEntity.ok(CollectorResponse.businessError(ex.getCode(), ex.getMessage(), null));
        }
        HttpStatus status = HttpStatus.resolve(ex.getHttpStatus());
        if (status == null) {
            status = HttpStatus.INTERNAL_SERVER_ERROR;
        }
        if (status.is5xxServerError()) {
            log.error("对外埋点接口发生服务端业务异常: httpStatus={}, code={}, reason={}",
                    status.value(), ex.getCode(), ex.getReason(), ex);
        }
        return ResponseEntity.status(status)
                .body(CollectorResponse.statusError(status.value(), ex.getCode(), ex.getMessage(), null));
    }

    /**
     * 处理请求体不可读或 JSON 语法错误：若根因属于 413 超大包保护则严格返回 HTTP 413，否则映射为 100400。
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<CollectorResponse<Void>> handleHttpMessageNotReadable(HttpMessageNotReadableException ex) {
        if (RequestBodySizeLimitFilter.isPayloadTooLargeCause(ex)) {
            return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE)
                    .body(CollectorResponse.statusError(
                            HttpStatus.PAYLOAD_TOO_LARGE.value(),
                            CollectorErrorCode.ERR_PAYLOAD_TOO_LARGE
                    ));
        }
        log.debug("埋点请求体 JSON 解析失败: {}", ex.getMessage());
        return ResponseEntity.ok(CollectorResponse.businessError(CollectorErrorCode.ERR_REQUEST));
    }

    /**
     * 处理 Spring Boot 3.5 全部参数校验与绑定异常，统一按对外上报契约映射为 ERR_REQUEST (100400)。
     */
    @ExceptionHandler({
            MethodArgumentNotValidException.class,
            HandlerMethodValidationException.class,
            ConstraintViolationException.class,
            BindException.class,
            MissingServletRequestParameterException.class,
            MissingRequestHeaderException.class,
            MethodArgumentTypeMismatchException.class,
            IllegalArgumentException.class
    })
    public ResponseEntity<CollectorResponse<Void>> handleValidationAndBadRequest(Exception ex) {
        log.debug("埋点请求参数校验失败: {}", ex.getMessage());
        return ResponseEntity.ok(CollectorResponse.businessError(CollectorErrorCode.ERR_REQUEST));
    }

    /**
     * 兜底处理未预期内部异常：记录完整服务端堆栈并严格返回真实 HTTP 500 状态码，绝不误返 HTTP 200。
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<CollectorResponse<Void>> handleUnexpected(Exception ex) {
        log.error("event-collector 对外上报接口捕获未预期异常", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(CollectorResponse.statusError(
                        HttpStatus.INTERNAL_SERVER_ERROR.value(),
                        CollectorErrorCode.ERR_SERVER
                ));
    }
}
