package com.krikbuzz.live.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.live.common.dto.ErrorResponse;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * Caps HTTP request body size (64 KB default) to protect against oversized payloads
 * (both Content-Length and chunked transfer bodies).
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestBodySizeLimitFilter extends OncePerRequestFilter {

    public static final long MAX_BODY_BYTES = 65_536L; // 64 KB

    private final ObjectMapper objectMapper;
    private final long maxBytes;

    @Autowired
    public RequestBodySizeLimitFilter(ObjectMapper objectMapper) {
        this(objectMapper, MAX_BODY_BYTES);
    }

    RequestBodySizeLimitFilter(ObjectMapper objectMapper, long maxBytes) {
        this.objectMapper = objectMapper;
        this.maxBytes = maxBytes;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        long contentLength = request.getContentLengthLong();
        if (contentLength > maxBytes) {
            writePayloadTooLarge(response);
            return;
        }
        try {
            filterChain.doFilter(new LimitedBodyRequestWrapper(request, maxBytes), response);
        } catch (PayloadTooLargeException ex) {
            if (!response.isCommitted()) {
                writePayloadTooLarge(response);
            }
        }
    }

    private void writePayloadTooLarge(HttpServletResponse response) throws IOException {
        response.setStatus(HttpStatus.PAYLOAD_TOO_LARGE.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(
                response.getOutputStream(),
                new ErrorResponse("Request body exceeds maximum allowed size", "PAYLOAD_TOO_LARGE")
        );
    }

    static final class PayloadTooLargeException extends IOException {
        PayloadTooLargeException() {
            super("Request body exceeds maximum allowed size");
        }
    }

    private static final class LimitedBodyRequestWrapper extends HttpServletRequestWrapper {
        private final long maxBytes;
        private ServletInputStream limitedStream;
        private BufferedReader reader;

        LimitedBodyRequestWrapper(HttpServletRequest request, long maxBytes) {
            super(request);
            this.maxBytes = maxBytes;
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            if (limitedStream == null) {
                limitedStream = new LimitedServletInputStream(super.getInputStream(), maxBytes);
            }
            return limitedStream;
        }

        @Override
        public BufferedReader getReader() throws IOException {
            if (reader == null) {
                reader = new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
            }
            return reader;
        }
    }

    private static final class LimitedServletInputStream extends ServletInputStream {
        private final ServletInputStream delegate;
        private final long maxBytes;
        private long totalRead = 0;

        LimitedServletInputStream(ServletInputStream delegate, long maxBytes) {
            this.delegate = delegate;
            this.maxBytes = maxBytes;
        }

        private void count(long n) throws IOException {
            if (n > 0) {
                totalRead += n;
                if (totalRead > maxBytes) {
                    throw new PayloadTooLargeException();
                }
            }
        }

        @Override
        public int read() throws IOException {
            int b = delegate.read();
            if (b != -1) {
                count(1);
            }
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = delegate.read(b, off, len);
            count(n);
            return n;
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
