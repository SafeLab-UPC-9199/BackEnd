package com.test.backend.shared.interfaces.rest.resources;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.time.Instant;

public record ApiErrorResource(int status, String error, String message, String path, Instant timestamp) {
    public static ResponseEntity<ApiErrorResource> response(HttpStatus status, String message, HttpServletRequest request) {
        String path = request != null ? request.getRequestURI() : "";
        String safeMessage = (message != null && !message.isBlank()) ? message : status.getReasonPhrase();
        return ResponseEntity.status(status)
                .body(new ApiErrorResource(status.value(), status.getReasonPhrase(), safeMessage, path, Instant.now()));
    }
}
