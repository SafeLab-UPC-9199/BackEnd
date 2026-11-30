package com.test.backend.shared.interfaces.rest;

import com.test.backend.shared.interfaces.rest.resources.ApiErrorResource;
import io.github.resilience4j.ratelimiter.RequestNotPermitted;
import jakarta.persistence.EntityNotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.time.Instant;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.stream.Collectors;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Map<String, HttpStatus> NAMED_STATUSES = Map.of(
            "AuthenticationException", HttpStatus.UNAUTHORIZED,
            "InvalidTwoFactorCodeException", HttpStatus.UNAUTHORIZED,
            "UserNotConfirmedException", HttpStatus.UNAUTHORIZED,
            "AccessDeniedException", HttpStatus.FORBIDDEN,
            "AuthorizationDeniedException", HttpStatus.FORBIDDEN,
            "UserAlreadyExistsException", HttpStatus.CONFLICT,
            "AccountLockedException", HttpStatus.LOCKED
    );

    @ExceptionHandler({
            IllegalArgumentException.class,
            HttpMessageNotReadableException.class,
            MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class
    })
    public ResponseEntity<ApiErrorResource> handleBadRequest(Exception ex, HttpServletRequest request) {
        return build(HttpStatus.BAD_REQUEST, ex.getMessage(), request);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiErrorResource> handleValidation(MethodArgumentNotValidException ex, HttpServletRequest request) {
        String message = ex.getBindingResult().getFieldErrors().stream()
                .map(err -> err.getField() + ": " + err.getDefaultMessage())
                .collect(Collectors.joining("; "));
        return build(HttpStatus.BAD_REQUEST, message.isBlank() ? "Validation failed" : message, request);
    }

    @ExceptionHandler({NoSuchElementException.class, EntityNotFoundException.class, NoResourceFoundException.class})
    public ResponseEntity<ApiErrorResource> handleNotFound(Exception ex, HttpServletRequest request) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage(), request);
    }

    @ExceptionHandler({DataIntegrityViolationException.class, IllegalStateException.class})
    public ResponseEntity<ApiErrorResource> handleConflict(Exception ex, HttpServletRequest request) {
        return build(HttpStatus.CONFLICT, ex.getMessage(), request);
    }

    @ExceptionHandler(RequestNotPermitted.class)
    public ResponseEntity<ApiErrorResource> handleTooManyRequests(RequestNotPermitted ex, HttpServletRequest request) {
        return build(HttpStatus.TOO_MANY_REQUESTS, ex.getMessage(), request);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ApiErrorResource> handleResponseStatus(ResponseStatusException ex, HttpServletRequest request) {
        HttpStatus status = HttpStatus.resolve(ex.getStatusCode().value());
        return build(status != null ? status : HttpStatus.INTERNAL_SERVER_ERROR, ex.getReason(), request);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResource> handleFallback(Exception ex, HttpServletRequest request) {
        HttpStatus status = resolveNamedStatus(ex);
        if (status == null) {
            ResponseStatus ann = AnnotatedElementUtils.findMergedAnnotation(ex.getClass(), ResponseStatus.class);
            status = ann != null ? ann.code() : HttpStatus.INTERNAL_SERVER_ERROR;
        }
        String message = status == HttpStatus.INTERNAL_SERVER_ERROR ? "Internal server error" : ex.getMessage();
        return build(status, message, request);
    }

    private static HttpStatus resolveNamedStatus(Throwable ex) {
        for (Class<?> type = ex.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            HttpStatus status = NAMED_STATUSES.get(type.getSimpleName());
            if (status != null) {
                return status;
            }
        }
        return null;
    }

    private static ResponseEntity<ApiErrorResource> build(HttpStatus status, String message, HttpServletRequest request) {
        String path = request != null ? request.getRequestURI() : "";
        String safeMessage = (message == null || message.isBlank()) ? status.getReasonPhrase() : message;
        return ResponseEntity.status(status).body(new ApiErrorResource(
                status.value(), status.getReasonPhrase(), safeMessage, path, Instant.now()));
    }
}
