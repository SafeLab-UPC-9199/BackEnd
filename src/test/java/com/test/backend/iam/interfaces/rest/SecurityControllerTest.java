package com.test.backend.iam.interfaces.rest;

import com.test.backend.iam.application.internal.security.AccountProtectionService;
import com.test.backend.iam.application.internal.security.SecurityAuditService;
import com.test.backend.iam.application.internal.security.SessionAuditService;
import com.test.backend.iam.application.internal.security.TwoFactorService;
import com.test.backend.iam.domain.model.aggregates.User;
import com.test.backend.iam.domain.model.entities.UserSession;
import com.test.backend.iam.infrastructure.hashing.bcrypt.services.HashingServiceImpl;
import com.test.backend.iam.infrastructure.persistence.jpa.repositories.UserRepository;
import com.test.backend.iam.infrastructure.persistence.jpa.repositories.UserSessionRepository;
import com.test.backend.iam.infrastructure.tokens.jwt.services.TokenServiceImpl;
import com.test.backend.shared.application.CurrentWorkspaceService;
import com.test.backend.shared.interfaces.rest.resources.ApiErrorResource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class SecurityControllerTest {

    private UserRepository userRepository;
    private UserSessionRepository sessionRepository;
    private SecurityAuditService securityAuditService;
    private CurrentWorkspaceService currentWorkspaceService;
    private TwoFactorService twoFactorService;
    private SecurityController controller;
    private User user;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        sessionRepository = mock(UserSessionRepository.class);
        securityAuditService = mock(SecurityAuditService.class);
        currentWorkspaceService = mock(CurrentWorkspaceService.class);
        var hashingService = new HashingServiceImpl();
        twoFactorService = new TwoFactorService(hashingService);
        var sessionAuditService = new SessionAuditService(sessionRepository);
        var accountProtection = new AccountProtectionService(userRepository);

        controller = new SecurityController(
                userRepository,
                hashingService,
                twoFactorService,
                sessionAuditService,
                accountProtection,
                securityAuditService,
                currentWorkspaceService,
                new TokenServiceImpl()
        );

        user = new User("sec@safelab.com", hashingService.encode("Pass123!"), "Sec User");
        ReflectionTestUtils.setField(user, "id", 42L);
        when(currentWorkspaceService.getCurrentUserEmail()).thenReturn(Optional.of("sec@safelab.com"));
        when(currentWorkspaceService.getCurrentWorkspaceId()).thenReturn(Optional.of(3L));
        when(userRepository.findByEmail("sec@safelab.com")).thenReturn(Optional.of(user));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        when(sessionRepository.save(any(UserSession.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void enablesAndDisablesTwoFactorWithPasswordOrCode() {
        var req = new MockHttpServletRequest("POST", "/api/v1/security/2fa");
        var setupRes = controller.setupTwoFactor(req);
        assertEquals(HttpStatus.OK, setupRes.getStatusCode());
        @SuppressWarnings("unchecked")
        var setupBody = (Map<String, Object>) setupRes.getBody();
        String secret = (String) setupBody.get("secret");

        String code = twoFactorService.generateTotp(secret, Instant.now().getEpochSecond() / 30L);
        var enableRes = controller.enableTwoFactor(new SecurityController.CodeRequest(code), req);
        assertEquals(HttpStatus.OK, enableRes.getStatusCode());
        assertTrue(user.isTwoFactorEnabled());

        var badPass = controller.disableTwoFactor(new SecurityController.DisableTwoFactorRequest("WrongPass", null), req);
        assertEquals(HttpStatus.BAD_REQUEST, badPass.getStatusCode());
        assertInstanceOf(ApiErrorResource.class, badPass.getBody());

        assertEquals(HttpStatus.BAD_REQUEST,
                controller.disableTwoFactor(new SecurityController.DisableTwoFactorRequest(null, null), req).getStatusCode());

        assertEquals(HttpStatus.OK,
                controller.disableTwoFactor(new SecurityController.DisableTwoFactorRequest(null, code), req).getStatusCode());
        assertFalse(user.isTwoFactorEnabled());

        user.setTwoFactorSecret(secret);
        controller.enableTwoFactor(new SecurityController.CodeRequest(
                twoFactorService.generateTotp(secret, Instant.now().getEpochSecond() / 30L)), req);
        assertEquals(HttpStatus.OK,
                controller.disableTwoFactor(new SecurityController.DisableTwoFactorRequest("Pass123!", null), req).getStatusCode());
        assertFalse(user.isTwoFactorEnabled());
    }

    @Test
    void listsAndRevokesActiveSessionsAndAuditsRevocation() {
        var session = new UserSession(
                "sess-1", 42L, "sec@safelab.com", 3L,
                "192.168.1.10", "Mozilla/5.0", "Lima",
                Instant.now(), Instant.now().plusSeconds(3600)
        );
        when(sessionRepository.findByUserIdAndRevokedFalseAndExpiresAtAfterOrderByLastActivityAtDesc(eq(42L), any()))
                .thenReturn(List.of(session));
        when(sessionRepository.findBySessionId("sess-1")).thenReturn(Optional.of(session));

        var req = new MockHttpServletRequest();
        req.setAttribute("sessionId", "sess-1");
        var listRes = controller.listSessions(req);
        assertEquals(HttpStatus.OK, listRes.getStatusCode());
        @SuppressWarnings("unchecked")
        var list = (List<Map<String, Object>>) listRes.getBody();
        assertEquals(1, list.size());
        assertEquals(true, list.get(0).get("current"));

        var delRes = controller.revokeSession("sess-1", new MockHttpServletRequest());
        assertEquals(HttpStatus.NO_CONTENT, delRes.getStatusCode());
        assertTrue(session.isRevoked());
        verify(securityAuditService).record(eq("security.session.revoked"), eq("sec@safelab.com"), eq(3L), anyString(), anyString());
    }
}
