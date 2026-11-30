package com.test.backend.iam.infrastructure.authorization.sfs.pipeline;

import com.test.backend.iam.application.internal.security.SessionAuditService;
import com.test.backend.iam.infrastructure.authorization.sfs.model.UserDetailsImpl;
import com.test.backend.iam.infrastructure.tokens.jwt.BearerTokenService;
import com.test.backend.iam.infrastructure.tokens.jwt.services.TokenServiceImpl;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetailsService;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BearerAuthorizationRequestFilterTest {

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void rejectsRevokedSessionWith401() throws Exception {
        var tokenService = mock(BearerTokenService.class);
        var userDetailsService = mock(UserDetailsService.class);
        var sessionAuditService = mock(SessionAuditService.class);
        var filter = new BearerAuthorizationRequestFilter(tokenService, userDetailsService, sessionAuditService);

        var req = new MockHttpServletRequest("GET", "/api/v1/security/sessions");
        var res = new MockHttpServletResponse();
        var chain = mock(FilterChain.class);

        when(tokenService.getBearerTokenFrom(req)).thenReturn("tok");
        when(tokenService.validateToken("tok")).thenReturn(true);
        when(tokenService.getIssuerFromToken("tok")).thenReturn(TokenServiceImpl.ISSUER);
        when(tokenService.getSessionIdFromToken("tok")).thenReturn("sess-revoked");
        when(sessionAuditService.isSessionActive("sess-revoked")).thenReturn(false);

        filter.doFilter(req, res, chain);

        assertEquals(401, res.getStatus());
        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verifyNoInteractions(chain);
    }

    @Test
    void rejectsForeignIssuerWith401() throws Exception {
        var tokenService = mock(BearerTokenService.class);
        var userDetailsService = mock(UserDetailsService.class);
        var sessionAuditService = mock(SessionAuditService.class);
        var filter = new BearerAuthorizationRequestFilter(tokenService, userDetailsService, sessionAuditService);

        var req = new MockHttpServletRequest("GET", "/api/v1/security/status");
        var res = new MockHttpServletResponse();
        var chain = mock(FilterChain.class);

        when(tokenService.getBearerTokenFrom(req)).thenReturn("tok");
        when(tokenService.validateToken("tok")).thenReturn(true);
        when(tokenService.getIssuerFromToken("tok")).thenReturn("other-issuer");

        filter.doFilter(req, res, chain);

        assertEquals(401, res.getStatus());
        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verifyNoInteractions(chain);
    }

    @Test
    void authenticatesActiveSessionAndSetsSessionIdAttribute() throws Exception {
        var tokenService = mock(BearerTokenService.class);
        var userDetailsService = mock(UserDetailsService.class);
        var sessionAuditService = mock(SessionAuditService.class);
        var filter = new BearerAuthorizationRequestFilter(tokenService, userDetailsService, sessionAuditService);

        var req = new MockHttpServletRequest("GET", "/api/v1/security/sessions");
        var res = new MockHttpServletResponse();
        var chain = mock(FilterChain.class);

        when(tokenService.getBearerTokenFrom(req)).thenReturn("tok");
        when(tokenService.validateToken("tok")).thenReturn(true);
        when(tokenService.getIssuerFromToken("tok")).thenReturn(TokenServiceImpl.ISSUER);
        when(tokenService.getSessionIdFromToken("tok")).thenReturn("sess-ok");
        when(sessionAuditService.isSessionActive("sess-ok")).thenReturn(true);
        when(tokenService.getEmailFromToken("tok")).thenReturn("admin@safelab.com");
        when(userDetailsService.loadUserByUsername("admin@safelab.com"))
                .thenReturn(new UserDetailsImpl("admin@safelab.com", "pw", List.of()));

        filter.doFilter(req, res, chain);

        assertNotNull(SecurityContextHolder.getContext().getAuthentication());
        assertEquals("sess-ok", req.getAttribute("sessionId"));
        verify(chain).doFilter(req, res);
    }
}
