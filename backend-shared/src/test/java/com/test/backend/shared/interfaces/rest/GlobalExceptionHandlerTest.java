package com.test.backend.shared.interfaces.rest;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;

import java.util.NoSuchElementException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void mapsCommonExceptionsToStandardApiErrorResource() {
        var req = new MockHttpServletRequest("GET", "/api/v1/test");

        var bad = handler.handleBadRequest(new IllegalArgumentException("bad input"), req);
        assertEquals(400, bad.getStatusCode().value());
        assertEquals("bad input", bad.getBody().message());
        assertEquals("/api/v1/test", bad.getBody().path());
        assertNotNull(bad.getBody().timestamp());

        var notFound = handler.handleNotFound(new NoSuchElementException("missing"), req);
        assertEquals(404, notFound.getStatusCode().value());

        var conflict = handler.handleConflict(new IllegalStateException("conflict"), req);
        assertEquals(409, conflict.getStatusCode().value());

        var locked = handler.handleResponseStatus(new ResponseStatusException(HttpStatus.LOCKED, "locked"), req);
        assertEquals(423, locked.getStatusCode().value());

        var internal = handler.handleFallback(new RuntimeException("boom"), req);
        assertEquals(500, internal.getStatusCode().value());
        assertEquals("Internal server error", internal.getBody().message());
    }
}
