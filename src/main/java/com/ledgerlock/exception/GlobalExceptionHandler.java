package com.ledgerlock.exception;

import com.ledgerlock.service.AuditService;
import jakarta.persistence.OptimisticLockException;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.net.URI;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private static final String BASE_PROBLEM_URI = "https://ledgerlock.dev/problems/";

    @ExceptionHandler(AccountNotFoundException.class)
    public ProblemDetail handleAccountNotFound(AccountNotFoundException ex, HttpServletRequest request) {
        return buildProblem(
                HttpStatus.NOT_FOUND, "account-not-found", "Account Not Found", "ACCOUNT_NOT_FOUND", ex.getMessage(), request
        );
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ProblemDetail handleNotFound(ResourceNotFoundException ex, HttpServletRequest request) {
        return buildProblem(
                HttpStatus.NOT_FOUND, "resource-not-found", "Resource Not Found", "RESOURCE_NOT_FOUND", ex.getMessage(), request
        );
    }

    @ExceptionHandler(InsufficientFundsException.class)
    public ProblemDetail handleInsufficientFunds(InsufficientFundsException ex, HttpServletRequest request) {
        return buildProblem(
                HttpStatus.UNPROCESSABLE_ENTITY,
                "insufficient-funds",
                "Insufficient Funds",
                "INSUFFICIENT_FUNDS",
                ex.getMessage(),
                request
        );
    }

    @ExceptionHandler(CurrencyMismatchException.class)
    public ProblemDetail handleCurrencyMismatch(CurrencyMismatchException ex, HttpServletRequest request) {
        return buildProblem(
                HttpStatus.UNPROCESSABLE_ENTITY,
                "currency-mismatch",
                "Currency Mismatch",
                "CURRENCY_MISMATCH",
                ex.getMessage(),
                request
        );
    }

    @ExceptionHandler(AccountNotActiveException.class)
    public ProblemDetail handleAccountNotActive(AccountNotActiveException ex, HttpServletRequest request) {
        return buildProblem(
                HttpStatus.UNPROCESSABLE_ENTITY,
                "account-not-active",
                "Account Not Active",
                "ACCOUNT_NOT_ACTIVE",
                ex.getMessage(),
                request
        );
    }

    @ExceptionHandler(IdempotencyKeyReusedException.class)
    public ProblemDetail handleIdempotencyKeyReused(IdempotencyKeyReusedException ex, HttpServletRequest request) {
        return buildProblem(
                HttpStatus.UNPROCESSABLE_ENTITY,
                "idempotency-key-reused",
                "Idempotency Key Reused",
                "IDEMPOTENCY_KEY_REUSED",
                ex.getMessage(),
                request
        );
    }

    @ExceptionHandler(IdempotencyConflictException.class)
    public ResponseEntity<ProblemDetail> handleIdempotencyConflict(
            IdempotencyConflictException ex,
            HttpServletRequest request
    ) {
        ProblemDetail problem = buildProblem(
                HttpStatus.CONFLICT,
                "idempotency-in-progress",
                "Request In Progress",
                "IDEMPOTENCY_IN_PROGRESS",
                ex.getMessage(),
                request
        );
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(ex.getRetryAfterSeconds()))
                .body(problem);
    }

    @ExceptionHandler(TransactionAlreadyReversedException.class)
    public ProblemDetail handleAlreadyReversed(TransactionAlreadyReversedException ex, HttpServletRequest request) {
        return buildProblem(
                HttpStatus.CONFLICT,
                "transaction-already-reversed",
                "Transaction Already Reversed",
                "TRANSACTION_ALREADY_REVERSED",
                ex.getMessage(),
                request
        );
    }

    @ExceptionHandler(TransactionReversalNotAllowedException.class)
    public ProblemDetail handleReversalNotAllowed(
            TransactionReversalNotAllowedException ex,
            HttpServletRequest request
    ) {
        return buildProblem(
                HttpStatus.CONFLICT,
                "reversal-not-allowed",
                "Reversal Not Allowed",
                "REVERSAL_NOT_ALLOWED",
                ex.getMessage(),
                request
        );
    }

    @ExceptionHandler(ReversalBalanceViolationException.class)
    public ProblemDetail handleReversalBalanceViolation(
            ReversalBalanceViolationException ex,
            HttpServletRequest request
    ) {
        return buildProblem(
                HttpStatus.CONFLICT,
                "reversal-balance-violation",
                "Reversal Balance Violation",
                "REVERSAL_BALANCE_VIOLATION",
                ex.getMessage(),
                request
        );
    }

    @ExceptionHandler(DuplicateResourceException.class)
    public ProblemDetail handleDuplicate(DuplicateResourceException ex, HttpServletRequest request) {
        return buildProblem(
                HttpStatus.CONFLICT, "duplicate-resource", "Conflict", "DUPLICATE_RESOURCE", ex.getMessage(), request
        );
    }

    @ExceptionHandler({ObjectOptimisticLockingFailureException.class, OptimisticLockException.class})
    public ProblemDetail handleOptimisticLock(Exception ex, HttpServletRequest request) {
        log.warn("Optimistic lock conflict on {} {}", request.getMethod(), request.getRequestURI(), ex);
        return buildProblem(
                HttpStatus.CONFLICT,
                "optimistic-lock-conflict",
                "Concurrent Modification Conflict",
                "OPTIMISTIC_LOCK_CONFLICT",
                "The resource was concurrently modified; please retry the request",
                request
        );
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ProblemDetail handleDataIntegrityViolation(DataIntegrityViolationException ex, HttpServletRequest request) {
        log.warn("Data integrity violation on {} {}", request.getMethod(), request.getRequestURI(), ex);
        return buildProblem(
                HttpStatus.CONFLICT,
                "conflict",
                "Conflict",
                "DATA_INTEGRITY_VIOLATION",
                "Request conflicts with existing persisted state",
                request
        );
    }

    @ExceptionHandler(RateLimitExceededException.class)
    public ResponseEntity<ProblemDetail> handleRateLimitExceeded(
            RateLimitExceededException ex,
            HttpServletRequest request
    ) {
        ProblemDetail problem = buildProblem(
                HttpStatus.TOO_MANY_REQUESTS,
                "rate-limited",
                "Too Many Requests",
                "RATE_LIMITED",
                ex.getMessage(),
                request
        );
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(ex.getRetryAfterSeconds()))
                .body(problem);
    }

    @ExceptionHandler(PayloadTooLargeException.class)
    public ProblemDetail handlePayloadTooLarge(PayloadTooLargeException ex, HttpServletRequest request) {
        return buildProblem(
                HttpStatus.PAYLOAD_TOO_LARGE,
                "payload-too-large",
                "Payload Too Large",
                "PAYLOAD_TOO_LARGE",
                ex.getMessage(),
                request
        );
    }

    @ExceptionHandler(WeakPasswordException.class)
    public ProblemDetail handleWeakPassword(WeakPasswordException ex, HttpServletRequest request) {
        return buildProblem(
                HttpStatus.BAD_REQUEST, "weak-password", "Bad Request", "WEAK_PASSWORD", ex.getMessage(), request
        );
    }

    @ExceptionHandler(InvalidIdempotencyKeyException.class)
    public ProblemDetail handleInvalidIdempotencyKey(InvalidIdempotencyKeyException ex, HttpServletRequest request) {
        return buildProblem(
                HttpStatus.BAD_REQUEST,
                "invalid-idempotency-key",
                "Bad Request",
                "INVALID_IDEMPOTENCY_KEY",
                ex.getMessage(),
                request
        );
    }

    @ExceptionHandler(InvalidAmountException.class)
    public ProblemDetail handleInvalidAmount(InvalidAmountException ex, HttpServletRequest request) {
        return buildProblem(
                HttpStatus.BAD_REQUEST, "invalid-amount", "Bad Request", "INVALID_AMOUNT", ex.getMessage(), request
        );
    }

    @ExceptionHandler(InvalidCurrencyException.class)
    public ProblemDetail handleInvalidCurrency(InvalidCurrencyException ex, HttpServletRequest request) {
        return buildProblem(
                HttpStatus.BAD_REQUEST, "invalid-currency", "Bad Request", "INVALID_CURRENCY", ex.getMessage(), request
        );
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail handleIllegalArgument(IllegalArgumentException ex, HttpServletRequest request) {
        return buildProblem(
                HttpStatus.BAD_REQUEST, "invalid-request", "Bad Request", "INVALID_REQUEST", ex.getMessage(), request
        );
    }

    @ExceptionHandler({InvalidTokenException.class, BadCredentialsException.class, DisabledException.class, AuthenticationException.class})
    public ProblemDetail handleAuthenticationError(Exception ex, HttpServletRequest request) {
        String detail = (ex instanceof BadCredentialsException || ex instanceof DisabledException)
                ? "Invalid email or password"
                : ex.getMessage();
        return buildProblem(
                HttpStatus.UNAUTHORIZED, "unauthorized", "Unauthorized", "UNAUTHORIZED", detail, request
        );
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ProblemDetail handleAccessDenied(AccessDeniedException ex, HttpServletRequest request) {
        return buildProblem(
                HttpStatus.FORBIDDEN, "forbidden", "Forbidden", "FORBIDDEN", ex.getMessage(), request
        );
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex,
            HttpHeaders headers,
            HttpStatusCode status,
            WebRequest request
    ) {
        ProblemDetail problem = buildProblemFromWebRequest(
                HttpStatus.BAD_REQUEST,
                "validation-error",
                "Validation Error",
                "VALIDATION_ERROR",
                "Request validation failed",
                request
        );

        Map<String, String> fieldErrors = new LinkedHashMap<>();
        for (FieldError error : ex.getBindingResult().getFieldErrors()) {
            fieldErrors.putIfAbsent(error.getField(), error.getDefaultMessage());
        }
        problem.setProperty("errors", fieldErrors);
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(problem);
    }

    @Override
    protected ResponseEntity<Object> handleServletRequestBindingException(
            ServletRequestBindingException ex,
            HttpHeaders headers,
            HttpStatusCode status,
            WebRequest request
    ) {
        String code = (ex instanceof MissingRequestHeaderException) ? "MISSING_HEADER" : "MISSING_REQUEST_PARAMETER";
        ProblemDetail problem = buildProblemFromWebRequest(
                HttpStatus.BAD_REQUEST,
                "missing-request-parameter",
                "Bad Request",
                code,
                ex.getMessage(),
                request
        );
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(problem);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(
            HttpMessageNotReadableException ex,
            HttpHeaders headers,
            HttpStatusCode status,
            WebRequest request
    ) {
        Throwable current = ex.getCause();
        while (current != null) {
            if (current instanceof PayloadTooLargeException ptl) {
                ProblemDetail tooLarge = buildProblemFromWebRequest(
                        HttpStatus.PAYLOAD_TOO_LARGE,
                        "payload-too-large",
                        "Payload Too Large",
                        "PAYLOAD_TOO_LARGE",
                        ptl.getMessage(),
                        request
                );
                return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).body(tooLarge);
            }
            current = current.getCause();
        }
        ProblemDetail problem = buildProblemFromWebRequest(
                HttpStatus.BAD_REQUEST,
                "malformed-json",
                "Bad Request",
                "MALFORMED_JSON",
                "Malformed JSON request body or invalid field value",
                request
        );
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(problem);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMediaTypeNotSupported(
            HttpMediaTypeNotSupportedException ex,
            HttpHeaders headers,
            HttpStatusCode status,
            WebRequest request
    ) {
        ProblemDetail problem = buildProblemFromWebRequest(
                HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                "unsupported-media-type",
                "Unsupported Media Type",
                "UNSUPPORTED_MEDIA_TYPE",
                "Content-Type '" + ex.getContentType() + "' is not supported",
                request
        );
        return ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE).body(problem);
    }

    @Override
    protected ResponseEntity<Object> handleHttpRequestMethodNotSupported(
            HttpRequestMethodNotSupportedException ex,
            HttpHeaders headers,
            HttpStatusCode status,
            WebRequest request
    ) {
        ProblemDetail problem = buildProblemFromWebRequest(
                HttpStatus.METHOD_NOT_ALLOWED,
                "method-not-allowed",
                "Method Not Allowed",
                "METHOD_NOT_ALLOWED",
                "HTTP method '" + ex.getMethod() + "' is not supported for this endpoint",
                request
        );
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).body(problem);
    }

    @Override
    protected ResponseEntity<Object> handleTypeMismatch(
            TypeMismatchException ex,
            HttpHeaders headers,
            HttpStatusCode status,
            WebRequest request
    ) {
        ProblemDetail problem = buildProblemFromWebRequest(
                HttpStatus.BAD_REQUEST,
                "invalid-parameter",
                "Bad Request",
                "INVALID_PARAMETER",
                "Invalid parameter value: " + ex.getValue(),
                request
        );
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(problem);
    }

    @ExceptionHandler(Exception.class)
    public ProblemDetail handleUnexpected(Exception ex, HttpServletRequest request) {
        String requestId = AuditService.currentRequestId();
        log.error("Unhandled exception [requestId={}] for {} {}", requestId, request.getMethod(), request.getRequestURI(), ex);
        return buildProblem(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "internal-error",
                "Internal Server Error",
                "INTERNAL_ERROR",
                "An unexpected internal error occurred. Reference requestId=" + requestId,
                request,
                requestId
        );
    }

    private ProblemDetail buildProblem(
            HttpStatus status,
            String slug,
            String title,
            String code,
            String detail,
            HttpServletRequest request
    ) {
        return buildProblem(status, slug, title, code, detail, request, AuditService.currentRequestId());
    }

    private ProblemDetail buildProblem(
            HttpStatus status,
            String slug,
            String title,
            String code,
            String detail,
            HttpServletRequest request,
            String requestId
    ) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create(BASE_PROBLEM_URI + slug));
        problem.setTitle(title);
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setProperty("code", code);
        problem.setProperty("timestamp", Instant.now().toString());
        problem.setProperty("requestId", requestId);
        return problem;
    }

    private ProblemDetail buildProblemFromWebRequest(
            HttpStatus status,
            String slug,
            String title,
            String code,
            String detail,
            WebRequest webRequest
    ) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create(BASE_PROBLEM_URI + slug));
        problem.setTitle(title);
        if (webRequest instanceof ServletWebRequest servletWebRequest) {
            problem.setInstance(URI.create(servletWebRequest.getRequest().getRequestURI()));
        }
        problem.setProperty("code", code);
        problem.setProperty("timestamp", Instant.now().toString());
        problem.setProperty("requestId", AuditService.currentRequestId());
        return problem;
    }
}
