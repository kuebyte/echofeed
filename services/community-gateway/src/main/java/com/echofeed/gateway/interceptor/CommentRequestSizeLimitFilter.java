package com.echofeed.gateway.interceptor;

import com.echofeed.gateway.controller.GatewayResponses;
import com.echofeed.gateway.exception.CommentGatewayException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.function.IntSupplier;

/**
 * 评论与互动提醒路由请求体有界流保护过滤器：
 * 对未知长度（如 chunked）的评论写请求提供实时字节上限计数，越界时抛出 {@link CommentGatewayException}
 * 并在 DispatcherServlet 中由 {@code GatewayExceptionHandler} 统一渲染 HTTP 200 / code 413 {@code request_too_large}。
 */
public class CommentRequestSizeLimitFilter extends OncePerRequestFilter {

    private final IntSupplier maxBodyBytesSupplier;

    public CommentRequestSizeLimitFilter(IntSupplier maxBodyBytesSupplier) {
        this.maxBodyBytesSupplier = maxBodyBytesSupplier;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !GatewayResponses.isCommentRequestPath(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        int maxBytes = Math.max(maxBodyBytesSupplier.getAsInt(), 1024);
        filterChain.doFilter(new BoundedBodyHttpServletRequestWrapper(request, maxBytes), response);
    }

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
                    throw CommentGatewayException.requestTooLarge();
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
                    throw CommentGatewayException.requestTooLarge();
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
