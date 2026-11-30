package com.test.backend.shared.interfaces.rest;

import com.test.backend.iam.domain.model.exceptions.AccountLockedException;
import com.test.backend.iam.domain.model.exceptions.InvalidTwoFactorCodeException;
import com.test.backend.iam.domain.model.exceptions.UserAlreadyExistsException;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void mapsAllStandardExceptionsToApiErrorResource() {
        var request = new MockHttpServletRequest("GET", "/api/v1/test");

        var r400 = handler.handleBadRequest(new IllegalArgumentException("bad input"), request);
        assertEquals(400, r400.getStatusCode().value());
        assertEquals("bad input", r400.getBody().message());
        assertEquals("/api/v1/test", r400.getBody().path());
        assertNotNull(r400.getBody().timestamp());

        var r401 = handler.handleUnauthorized(new InvalidTwoFactorCodeException("bad 2fa"), request);
        assertEquals(401, r401.getStatusCode().value());

        var r403 = handler.handleForbidden(new AccessDeniedException("denied"), request);
        assertEquals(403, r403.getStatusCode().value());

        var r404 = handler.handleNotFound(new EntityNotFoundException("missing"), request);
        assertEquals(404, r404.getStatusCode().value());

        var r409 = handler.handleConflict(new UserAlreadyExistsException("exists"), request);
        assertEquals(409, r409.getStatusCode().value());

        var r423 = handler.handleLocked(new AccountLockedException("locked", Instant.now().plusSeconds(60)), request);
        assertEquals(423, r423.getStatusCode().value());

        var rStatus = handler.handleResponseStatus(new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "slow down"), request);
        assertEquals(429, rStatus.getStatusCode().value());
        assertEquals("slow down", rStatus.getBody().message());

        var r500 = handler.handleGeneric(new RuntimeException("boom"), request);
        assertEquals(500, r500.getStatusCode().value());
    }
}
