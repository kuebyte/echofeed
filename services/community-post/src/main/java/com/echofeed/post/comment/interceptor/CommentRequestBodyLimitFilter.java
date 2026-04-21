package com.echofeed.post.comment.interceptor;

import com.echofeed.post.comment.exception.CommentRequestTooLargeException;
import com.echofeed.post.comment.manager.CommentSettingsManager;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 评论接口流式请求体字节上限保护过滤器（防 chunked 传输绕过 {@code Content-Length} 注入超大载荷），
 * 同时在 {@code finally} 中兜底清理 {@link CommentActorContext} 防止线程污染。
 */
@RequiredArgsConstructor
public class CommentRequestBodyLimitFilter extends OncePerRequestFilter {

    private final CommentSettingsManager settingsManager;

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        int maxBytes = settingsManager.requestBodyMaxBytes();
        try {
            filterChain.doFilter(new LimitedBodyRequestWrapper(request, maxBytes), response);
        } finally {
            CommentActorContext.clear();
        }
    }

    private static final class LimitedBodyRequestWrapper extends HttpServletRequestWrapper {

        private final int maxBytes;

        private LimitedBodyRequestWrapper(HttpServletRequest request, int maxBytes) {
            super(request);
            this.maxBytes = maxBytes;
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            return new CountingServletInputStream(super.getInputStream(), maxBytes);
        }
    }

    private static final class CountingServletInputStream extends ServletInputStream {

        private final ServletInputStream delegate;
        private final int maxBytes;
        private long totalRead;

        private CountingServletInputStream(ServletInputStream delegate, int maxBytes) {
            this.delegate = delegate;
            this.maxBytes = maxBytes;
        }

        @Override
        public int read() throws IOException {
            int b = delegate.read();
            if (b != -1) {
                totalRead++;
                checkLimit();
            }
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = delegate.read(b, off, len);
            if (n > 0) {
                totalRead += n;
                checkLimit();
            }
            return n;
        }

        private void checkLimit() {
            if (totalRead > maxBytes) {
                throw new CommentRequestTooLargeException(maxBytes);
            }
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
    }
}
