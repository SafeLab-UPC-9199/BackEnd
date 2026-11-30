package com.test.backend.alerts.interfaces.rest;

import com.test.backend.alerts.application.internal.eventhandlers.OutboxEventPublishedHandler;
import com.test.backend.shared.application.CurrentWorkspaceService;
import com.test.backend.shared.domain.model.entities.SharedEventOutbox;
import com.test.backend.shared.infrastructure.persistence.jpa.repositories.SharedEventOutboxRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OutboxAdminControllerTest {

    @Mock
    private SharedEventOutboxRepository sharedEventOutboxRepository;

    @Mock
    private OutboxEventPublishedHandler outboxEventPublishedHandler;

    @Mock
    private CurrentWorkspaceService currentWorkspaceService;

    @InjectMocks
    private OutboxAdminController controller;

    @BeforeEach
    void defaults() {
        lenient().when(currentWorkspaceService.isCurrentUserAdmin()).thenReturn(false);
    }

    private void asAdmin() {
        when(currentWorkspaceService.isCurrentUserAdmin()).thenReturn(true);
    }

    @Test
    @DisplayName("retryFailed re-queues a FAILED event and returns 202 when caller is admin")
    void retryFailed_ShouldReturnAccepted_WhenEventIsRequeued() {
        asAdmin();
        when(sharedEventOutboxRepository.requeueFailedById(7L)).thenReturn(1);

        var response = controller.retryFailed(7L);

        assertEquals(202, response.getStatusCode().value());
        assertEquals("REQUEUED", response.getBody().get("status"));
        verify(sharedEventOutboxRepository).requeueFailedById(7L);
    }

    @Test
    @DisplayName("retryFailed returns 403 for non-administrators")
    void retryFailed_ShouldReturnForbidden_ForNonAdmin() {
        var response = controller.retryFailed(7L);

        assertEquals(403, response.getStatusCode().value());
        verify(sharedEventOutboxRepository, never()).requeueFailedById(any());
    }

    @Test
    @DisplayName("retryFailed returns 404 when the event does not exist or is not FAILED")
    void retryFailed_ShouldReturnNotFound_WhenNothingRequeued() {
        asAdmin();
        when(sharedEventOutboxRepository.requeueFailedById(99L)).thenReturn(0);

        var response = controller.retryFailed(99L);

        assertEquals(404, response.getStatusCode().value());
        assertNull(response.getBody());
    }

    @Test
    @DisplayName("retryAllFailed re-queues every FAILED event for admins and reports the count")
    void retryAllFailed_ShouldReportRequeuedCount() {
        asAdmin();
        when(sharedEventOutboxRepository.requeueAllFailed()).thenReturn(4);

        var response = controller.retryAllFailed();

        assertEquals(202, response.getStatusCode().value());
        assertEquals("REQUEUED", response.getBody().get("status"));
        assertEquals(4, response.getBody().get("requeued"));
    }

    @Test
    @DisplayName("retryAllFailed returns 403 for non-administrators")
    void retryAllFailed_ShouldReturnForbidden_ForNonAdmin() {
        var response = controller.retryAllFailed();

        assertEquals(403, response.getStatusCode().value());
        verify(sharedEventOutboxRepository, never()).requeueAllFailed();
    }

    @Test
    @DisplayName("stats and failed return 403 for non-administrators")
    void statsAndFailed_ShouldReturnForbidden_ForNonAdmin() {
        assertEquals(403, controller.stats(new MockHttpServletRequest()).getStatusCode().value());
        assertEquals(403, controller.failed(50, new MockHttpServletRequest()).getStatusCode().value());
        verifyNoInteractions(sharedEventOutboxRepository);
    }

    @Test
    @DisplayName("admins see outbox stats and failed events")
    @SuppressWarnings("unchecked")
    void statsAndFailed_ShouldWork_ForAdmin() {
        asAdmin();
        var bad = new SharedEventOutbox("INCIDENT_RESOLVED", "Incident", "2", "{}", "10");
        bad.setStatus("FAILED");
        bad.setLastError("broker down");
        when(sharedEventOutboxRepository.findAll()).thenReturn(List.of(bad));
        when(outboxEventPublishedHandler.getDeliveredCount()).thenReturn(12L);

        var statsRes = controller.stats(new MockHttpServletRequest());
        assertEquals(200, statsRes.getStatusCode().value());
        assertEquals(1L, ((Map<String, Long>) statsRes.getBody()).get("failed"));

        var failedRes = controller.failed(50, new MockHttpServletRequest());
        assertEquals(200, failedRes.getStatusCode().value());
        assertEquals(1, ((List<?>) failedRes.getBody()).size());
    }
}
