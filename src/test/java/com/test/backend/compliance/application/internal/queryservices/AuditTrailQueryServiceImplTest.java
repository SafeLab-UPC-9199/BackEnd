package com.test.backend.compliance.application.internal.queryservices;

import com.test.backend.compliance.domain.model.aggregates.AuditTrail;
import com.test.backend.compliance.domain.model.queries.GetAuditTrailsQuery;
import com.test.backend.compliance.infrastructure.persistence.jpa.repositories.AuditTrailRepository;
import com.test.backend.shared.application.CurrentWorkspaceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuditTrailQueryServiceImplTest {

    @Mock
    private AuditTrailRepository auditTrailRepository;

    @Mock
    private CurrentWorkspaceService currentWorkspaceService;

    @InjectMocks
    private AuditTrailQueryServiceImpl service;

    private AuditTrail trailOrg10;
    private AuditTrail trailOrg99;
    private AuditTrail trailNullOrg;

    @BeforeEach
    void setUp() {
        trailOrg10 = new AuditTrail("tech@safelab.com", "SECURITY", "security.login.succeeded",
                "tech@safelab.com", 10L, "10.0.0.1", "ok");
        trailOrg99 = new AuditTrail("other@safelab.com", "SECURITY", "security.login.succeeded",
                "other@safelab.com", 99L, "10.0.0.2", "ok");
        trailNullOrg = new AuditTrail("100", "RESOLVE_INCIDENT", "tech@safelab.com",
                "ACKNOWLEDGED", "RESOLVED", "Resolved", "abc123");
    }

    @Test
    @DisplayName("Admin user gets all trails without workspace filtering (AAA)")
    void handle_ShouldReturnAllTrails_WhenUserIsAdmin() {
        when(auditTrailRepository.findAll(any(Sort.class)))
                .thenReturn(List.of(trailOrg10, trailOrg99));
        when(currentWorkspaceService.getCurrentWorkspaceId()).thenReturn(Optional.of(10L));
        when(currentWorkspaceService.isCurrentUserAdmin()).thenReturn(true);

        var result = service.handle(new GetAuditTrailsQuery(null, null));

        assertEquals(2, result.size());
    }

    @Test
    @DisplayName("Non-admin user without workspace throws AccessDeniedException (403)")
    void handle_ShouldThrowAccessDenied_WhenNonAdminWithoutWorkspace() {
        when(currentWorkspaceService.isCurrentUserAdmin()).thenReturn(false);
        when(currentWorkspaceService.getCurrentWorkspaceId()).thenReturn(Optional.empty());

        assertThrows(AccessDeniedException.class, () -> service.handle(new GetAuditTrailsQuery(null, null)));
        verifyNoInteractions(auditTrailRepository);
    }

    @Test
    @DisplayName("Non-admin user strictly sees only trails matching own organizationId")
    void handle_ShouldStrictlyFilterByOrganizationId_WhenUserIsNotAdmin() {
        when(auditTrailRepository.findAll(any(Sort.class)))
                .thenReturn(List.of(trailOrg10, trailOrg99, trailNullOrg));
        when(currentWorkspaceService.getCurrentWorkspaceId()).thenReturn(Optional.of(10L));
        when(currentWorkspaceService.isCurrentUserAdmin()).thenReturn(false);

        var result = service.handle(new GetAuditTrailsQuery(null, null));

        assertEquals(1, result.size());
        assertEquals(10L, result.get(0).getOrganizationId());
    }

    @Test
    @DisplayName("targetId filter uses dedicated repository method (AAA)")
    void handle_ShouldUseTargetIdFilter_WhenProvided() {
        when(auditTrailRepository.findByTargetId("100")).thenReturn(List.of(trailNullOrg));
        when(currentWorkspaceService.isCurrentUserAdmin()).thenReturn(true);
        when(currentWorkspaceService.getCurrentWorkspaceId()).thenReturn(Optional.empty());

        var result = service.handle(new GetAuditTrailsQuery("100", null));

        assertEquals(1, result.size());
        verify(auditTrailRepository).findByTargetId("100");
        verify(auditTrailRepository, never()).findAll(any(Sort.class));
    }

    @Test
    @DisplayName("action filter uses dedicated repository method (AAA)")
    void handle_ShouldUseActionFilter_WhenProvided() {
        when(auditTrailRepository.findByAction("RESOLVE_INCIDENT")).thenReturn(List.of(trailNullOrg));
        when(currentWorkspaceService.isCurrentUserAdmin()).thenReturn(true);
        when(currentWorkspaceService.getCurrentWorkspaceId()).thenReturn(Optional.empty());

        var result = service.handle(new GetAuditTrailsQuery(null, "RESOLVE_INCIDENT"));

        assertEquals(1, result.size());
        verify(auditTrailRepository).findByAction("RESOLVE_INCIDENT");
    }

    @Test
    @DisplayName("targetId and action together use combined repository method (AAA)")
    void handle_ShouldUseCombinedFilter_WhenBothProvided() {
        when(auditTrailRepository.findByTargetIdAndAction("100", "RESOLVE_INCIDENT"))
                .thenReturn(List.of(trailNullOrg));
        when(currentWorkspaceService.isCurrentUserAdmin()).thenReturn(true);
        when(currentWorkspaceService.getCurrentWorkspaceId()).thenReturn(Optional.empty());

        var result = service.handle(new GetAuditTrailsQuery("100", "RESOLVE_INCIDENT"));

        assertEquals(1, result.size());
        verify(auditTrailRepository).findByTargetIdAndAction("100", "RESOLVE_INCIDENT");
    }
}
