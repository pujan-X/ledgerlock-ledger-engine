package com.ledgerlock.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ledgerlock.exception.PayloadTooLargeException;
import com.ledgerlock.service.AuditService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.URI;
import java.time.Instant;

/**
 * Enforces a strict 64 KB maximum request body size across both declared Content-Length headers
 * and streamed/chunked request bodies.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class RequestSizeLimitFilter extends OncePerRequestFilter {

    public static final int MAX_BODY_BYTES = 65_536; // 64 KB

    private final ObjectMapper objectMapper;

    public RequestSizeLimitFilter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (request.getContentLengthLong() > MAX_BODY_BYTES) {
            writePayloadTooLarge(request, response);
            return;
        }

        HttpServletRequest wrapped = new BoundedBodyHttpServletRequest(request, MAX_BODY_BYTES);
        try {
            filterChain.doFilter(wrapped, response);
        } catch (PayloadTooLargeException ex) {
            if (!response.isCommitted()) {
                writePayloadTooLarge(request, response);
            }
        }
    }

    private void writePayloadTooLarge(HttpServletRequest request, HttpServletResponse response) throws IOException {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.PAYLOAD_TOO_LARGE,
                "Request body exceeds maximum allowed size of " + MAX_BODY_BYTES + " bytes"
        );
        problem.setType(URI.create("https://ledgerlock.dev/problems/payload-too-large"));
        problem.setTitle("Payload Too Large");
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setProperty("code", "PAYLOAD_TOO_LARGE");
        problem.setProperty("timestamp", Instant.now().toString());
        problem.setProperty("requestId", AuditService.currentRequestId());

        response.setStatus(HttpStatus.PAYLOAD_TOO_LARGE.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), problem);
    }

    private static final class BoundedBodyHttpServletRequest extends HttpServletRequestWrapper {

        private final int maxBytes;

        private BoundedBodyHttpServletRequest(HttpServletRequest request, int maxBytes) {
            super(request);
            this.maxBytes = maxBytes;
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            ServletInputStream delegate = super.getInputStream();
            return new ServletInputStream() {
                private int bytesRead = 0;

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
                public int read() throws IOException {
                    int b = delegate.read();
                    if (b != -1 && ++bytesRead > maxBytes) {
                        throw new PayloadTooLargeException(
                                "Request body exceeds maximum allowed size of " + maxBytes + " bytes"
                        );
                    }
                    return b;
                }

                @Override
                public int read(byte[] b, int off, int len) throws IOException {
                    int count = delegate.read(b, off, len);
                    if (count > 0) {
                        bytesRead += count;
                        if (bytesRead > maxBytes) {
                            throw new PayloadTooLargeException(
                                    "Request body exceeds maximum allowed size of " + maxBytes + " bytes"
                            );
                        }
                    }
                    return count;
                }
            };
        }
    }
}
