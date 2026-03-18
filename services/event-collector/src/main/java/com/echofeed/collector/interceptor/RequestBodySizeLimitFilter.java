package com.echofeed.collector.interceptor;

import com.echofeed.collector.enums.CollectorErrorCode;
import com.echofeed.collector.vo.CollectorResponse;
import io.github.kuebyte.base.core.exception.BusinessException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.function.IntSupplier;

/**
 * 埋点上报入口请求体体积上限保护过滤器：
 * <p>
 * 无论处于观测模式（{@code enforce=false}）还是频控拦截模式（{@code enforce=true}），均强制限制单次请求体最大字节数（默认 10 MiB）：
 * <ul>
 *     <li>声明了 {@code Content-Length} 且超限时零读取直接返回 HTTP 413；</li>
 *     <li>对 {@code Transfer-Encoding: chunked} 等流式请求通过有界 {@link ServletInputStream} 实时计数，越界立即中断读取并返回 HTTP 413，防止大包撑爆堆内存。</li>
 * </ul>
 */
@Slf4j
public class RequestBodySizeLimitFilter extends OncePerRequestFilter {

    private final IntSupplier maxBodyBytesSupplier;
    private final ObjectMapper objectMapper;

    public RequestBodySizeLimitFilter(IntSupplier maxBodyBytesSupplier, ObjectMapper objectMapper) {
        this.maxBodyBytesSupplier = maxBodyBytesSupplier;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        int maxBytes = maxBodyBytesSupplier.getAsInt();
        long contentLength = request.getContentLengthLong();
        if (contentLength > maxBytes) {
            log.warn("埋点请求 Content-Length 超出体长上限: uri={}, contentLength={}, limit={}",
                    request.getRequestURI(), contentLength, maxBytes);
            writePayloadTooLarge(response);
            return;
        }

        BoundedBodyHttpServletRequestWrapper wrappedRequest = new BoundedBodyHttpServletRequestWrapper(request, maxBytes);
        try {
            filterChain.doFilter(wrappedRequest, response);
        } catch (Throwable ex) {
            if (isPayloadTooLargeCause(ex)) {
                log.warn("埋点请求流式读取超出体长上限: uri={}, limit={}", request.getRequestURI(), maxBytes);
                writePayloadTooLarge(response);
                return;
            }
            if (ex instanceof ServletException servletEx) {
                throw servletEx;
            }
            if (ex instanceof IOException ioEx) {
                throw ioEx;
            }
            if (ex instanceof RuntimeException runtimeEx) {
                throw runtimeEx;
            }
            throw new ServletException(ex);
        }
    }

    /**
     * 沿异常因果链判定是否由有界流触发的 413 超大包异常引起。
     */
    public static boolean isPayloadTooLargeCause(Throwable throwable) {
        Throwable cursor = throwable;
        int depth = 0;
        while (cursor != null && depth < 16) {
            if (cursor instanceof BusinessException bizEx
                    && bizEx.getHttpStatus() == HttpStatus.PAYLOAD_TOO_LARGE.value()) {
                return true;
            }
            cursor = cursor.getCause();
            depth++;
        }
        return false;
    }

    private void writePayloadTooLarge(HttpServletResponse response) throws IOException {
        if (response.isCommitted()) {
            return;
        }
        response.setStatus(HttpStatus.PAYLOAD_TOO_LARGE.value());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(
                response.getWriter(),
                CollectorResponse.statusError(HttpStatus.PAYLOAD_TOO_LARGE.value(), CollectorErrorCode.ERR_PAYLOAD_TOO_LARGE)
        );
    }

    /**
     * 对输入流与字符读取器施加严格字节上限的请求包装器，覆盖未知长度的分块传输场景。
     */
    private static final class BoundedBodyHttpServletRequestWrapper extends HttpServletRequestWrapper {

        private final int maxBytes;
        private ServletInputStream boundedStream;
        private BufferedReader boundedReader;

        private BoundedBodyHttpServletRequestWrapper(HttpServletRequest request, int maxBytes) {
            super(request);
            this.maxBytes = maxBytes;
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            if (boundedStream == null) {
                boundedStream = new BoundedServletInputStream(super.getInputStream(), maxBytes);
            }
            return boundedStream;
        }

        @Override
        public BufferedReader getReader() throws IOException {
            if (boundedReader == null) {
                String encoding = getCharacterEncoding();
                Charset charset = (encoding != null && !encoding.isBlank())
                        ? Charset.forName(encoding)
                        : StandardCharsets.UTF_8;
                boundedReader = new BufferedReader(new InputStreamReader(getInputStream(), charset));
            }
            return boundedReader;
        }
    }

    /**
     * 带实时字节计数上限的 ServletInputStream 装饰器，超限时立即抛出 413 业务异常中止读取。
     */
    private static final class BoundedServletInputStream extends ServletInputStream {

        private final ServletInputStream delegate;
        private final int maxBytes;
        private long totalRead;

        private BoundedServletInputStream(ServletInputStream delegate, int maxBytes) {
            this.delegate = delegate;
            this.maxBytes = maxBytes;
        }

        @Override
        public int read() throws IOException {
            int ch = delegate.read();
            if (ch != -1) {
                totalRead++;
                if (totalRead > maxBytes) {
                    throw new BusinessException(CollectorErrorCode.ERR_PAYLOAD_TOO_LARGE);
                }
            }
            return ch;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int count = delegate.read(b, off, len);
            if (count > 0) {
                totalRead += count;
                if (totalRead > maxBytes) {
                    throw new BusinessException(CollectorErrorCode.ERR_PAYLOAD_TOO_LARGE);
                }
            }
            return count;
        }

        @Override
        public boolean isFinished() {
            return delegate.isFinished();
        }

        @Override
        public boolean isReady() {
            return delegate.isReady();
        }

        @Override
        public void setReadListener(ReadListener readListener) {
            delegate.setReadListener(readListener);
        }

        @Override
        public void close() throws IOException {
            delegate.close();
        }
    }
}
