package com.ledgerlock.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ledgerlock.exception.RateLimitExceededException;
import com.ledgerlock.security.LedgerUserPrincipal;
import com.ledgerlock.security.RateLimiterService;
import com.ledgerlock.service.AuditService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.URI;
import java.time.Instant;
import java.util.regex.Pattern;

/**
 * Enforces IP-based and per-user rate limits after JWT authentication has resolved the caller.
 * Uses {@code request.getRemoteAddr()} directly so spoofed {@code X-Forwarded-For} headers cannot
 * bypass rate limiting unless a trusted proxy is configured via Spring forward-headers strategy.
 */
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Pattern REVERSE_PATH_PATTERN =
            Pattern.compile("^/api/v1/transactions/[0-9a-fA-F-]+/reverse$");

    private final RateLimiterService rateLimiterService;
    private final ObjectMapper objectMapper;

    public RateLimitFilter(RateLimiterService rateLimiterService, ObjectMapper objectMapper) {
        this.rateLimiterService = rateLimiterService;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return "OPTIONS".equalsIgnoreCase(request.getMethod())
                || path.startsWith("/actuator/health");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        try {
            String clientIp = request.getRemoteAddr();
            String path = request.getRequestURI();
            String method = request.getMethod();

            rateLimiterService.checkApiIpLimit(clientIp);

            if ("POST".equalsIgnoreCase(method) && "/api/v1/auth/login".equals(path)) {
                rateLimiterService.checkLoginIpLimit(clientIp);
            }

            if ("POST".equalsIgnoreCase(method) && isMoneyMovementPath(path)) {
                Authentication auth = SecurityContextHolder.getContext().getAuthentication();
                if (auth != null && auth.getPrincipal() instanceof LedgerUserPrincipal principal) {
                    rateLimiterService.checkMoneyMovementUserLimit(principal.getUserId());
                }
            }

            filterChain.doFilter(request, response);
        } catch (RateLimitExceededException ex) {
            writeRateLimitedResponse(request, response, ex);
        }
    }

    private boolean isMoneyMovementPath(String path) {
        return "/api/v1/transfers".equals(path)
                || "/api/v1/deposits".equals(path)
                || "/api/v1/withdrawals".equals(path)
                || REVERSE_PATH_PATTERN.matcher(path).matches();
    }

    private void writeRateLimitedResponse(
            HttpServletRequest request,
            HttpServletResponse response,
            RateLimitExceededException ex
    ) throws IOException {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS, ex.getMessage());
        problem.setType(URI.create("https://ledgerlock.dev/problems/rate-limited"));
        problem.setTitle("Too Many Requests");
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setProperty("code", "RATE_LIMITED");
        problem.setProperty("timestamp", Instant.now().toString());
        problem.setProperty("requestId", AuditService.currentRequestId());

        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(ex.getRetryAfterSeconds()));
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), problem);
    }
}
