package com.test.backend.shared.infrastructure.filter;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.*;

class RateLimitingFilterTest {

    private final RateLimitingFilter filter = new RateLimitingFilter();

    private MockHttpServletResponse run(String uri) throws Exception {
        var request = new MockHttpServletRequest("POST", uri);
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();
        filter.doFilter(request, response, chain);
        return response;
    }

    @Test
    @DisplayName("returns 429 only after 60 requests per minute to the ingestion endpoint (AAA)")
    void doFilter_ShouldReturn429_AfterLimitExceeded() throws Exception {
        for (int i = 0; i < 60; i++) {
            assertEquals(200, run("/api/v1/telemetry/ingestion").getStatus());
        }
        var blocked = run("/api/v1/telemetry/ingestion");
        assertEquals(429, blocked.getStatus());
        assertTrue(blocked.getContentAsString().contains("\"status\":429"));
    }

    @Test
    @DisplayName("enforces per-IP limit across /api/** and excludes /actuator/** and /swagger/**")
    void doFilter_ShouldRateLimitApiAndExcludeDocsAndActuator() throws Exception {
        var tightFilter = new RateLimitingFilter(2, 2);
        assertEquals(200, runWithFilter(tightFilter, "/api/v1/authentication/sign-in").getStatus());
        assertEquals(200, runWithFilter(tightFilter, "/api/v1/authentication/sign-in").getStatus());
        var limited = runWithFilter(tightFilter, "/api/v1/authentication/sign-in");
        assertEquals(429, limited.getStatus());
        assertTrue(limited.getContentAsString().contains("\"error\":\"Too Many Requests\""));

        for (int i = 0; i < 5; i++) {
            assertEquals(200, runWithFilter(tightFilter, "/actuator/health").getStatus());
            assertEquals(200, runWithFilter(tightFilter, "/swagger/index.html").getStatus());
            assertEquals(200, runWithFilter(tightFilter, "/v3/api-docs").getStatus());
        }
    }

    private MockHttpServletResponse runWithFilter(RateLimitingFilter target, String uri) throws Exception {
        var request = new MockHttpServletRequest("GET", uri);
        var response = new MockHttpServletResponse();
        target.doFilter(request, response, new MockFilterChain());
        return response;
    }
}
