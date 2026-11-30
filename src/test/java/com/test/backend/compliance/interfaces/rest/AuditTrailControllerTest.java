package com.test.backend.compliance.interfaces.rest;

import com.test.backend.compliance.domain.model.aggregates.AuditTrail;
import com.test.backend.compliance.domain.model.queries.GetAuditTrailsQuery;
import com.test.backend.compliance.domain.services.AuditTrailQueryService;
import com.test.backend.shared.application.CurrentWorkspaceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuditTrailControllerTest {

    private AuditTrailQueryService queryService;
    private CurrentWorkspaceService currentWorkspaceService;
    private AuditTrailController controller;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        queryService = mock(AuditTrailQueryService.class);
        currentWorkspaceService = mock(CurrentWorkspaceService.class);
        controller = new AuditTrailController(queryService, currentWorkspaceService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    void nonAdminCrossOrganizationQueryReturnsForbidden() {
        when(currentWorkspaceService.isCurrentUserAdmin()).thenReturn(false);
        when(currentWorkspaceService.getCurrentWorkspaceId()).thenReturn(Optional.of(10L));

        var response = controller.getAuditTrails(null, null, null, 99L, null, null, new MockHttpServletRequest());

        assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
        verifyNoInteractions(queryService);
    }

    @Test
    void nonAdminWithoutWorkspaceReturnsForbidden() {
        when(currentWorkspaceService.isCurrentUserAdmin()).thenReturn(false);
        when(currentWorkspaceService.getCurrentWorkspaceId()).thenReturn(Optional.empty());

        var response = controller.getAuditTrails(null, null, null, null, null, null, new MockHttpServletRequest());

        assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
        verifyNoInteractions(queryService);
    }

    @Test
    void nonAdminForcesOwnWorkspaceOrganizationId() {
        when(currentWorkspaceService.isCurrentUserAdmin()).thenReturn(false);
        when(currentWorkspaceService.getCurrentWorkspaceId()).thenReturn(Optional.of(10L));
        when(queryService.handle(any())).thenReturn(List.of());

        var response = controller.getAuditTrails(null, null, "alice@safelab.io", null, null, null, new MockHttpServletRequest());

        assertEquals(HttpStatus.OK, response.getStatusCode());
        var captor = ArgumentCaptor.forClass(GetAuditTrailsQuery.class);
        verify(queryService).handle(captor.capture());
        assertEquals(10L, captor.getValue().organizationId());
        assertEquals("alice@safelab.io", captor.getValue().user());
    }

    @Test
    void adminQueriesAnyOrgAndBindsFiltersOverHttp() throws Exception {
        when(currentWorkspaceService.isCurrentUserAdmin()).thenReturn(true);
        var entry = new AuditTrail("alice@safelab.io", "SECURITY", "security.login.succeeded",
                "alice@safelab.io", 10L, "10.0.0.1", "ok");
        when(queryService.handle(any())).thenReturn(List.of(entry));

        mockMvc.perform(get("/api/v1/audit-trails")
                        .param("user", "alice@safelab.io")
                        .param("organizationId", "10")
                        .param("from", "2026-11-26T00:00:00Z")
                        .param("to", "2026-11-26T23:59:59Z"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].actor").value("alice@safelab.io"))
                .andExpect(jsonPath("$[0].organizationId").value(10))
                .andExpect(jsonPath("$[0].targetType").value("SECURITY"));

        var captor = ArgumentCaptor.forClass(GetAuditTrailsQuery.class);
        verify(queryService).handle(captor.capture());
        assertEquals(Instant.parse("2026-11-26T00:00:00Z"), captor.getValue().from());
        assertEquals(Instant.parse("2026-11-26T23:59:59Z"), captor.getValue().to());
    }

    @Test
    void adminCanQueryAllOrganizationsWhenOrgParamOmitted() {
        when(currentWorkspaceService.isCurrentUserAdmin()).thenReturn(true);
        when(queryService.handle(any())).thenReturn(List.of());

        assertEquals(HttpStatus.OK, controller.getAuditTrails(null, null, null, null, null, null, new MockHttpServletRequest()).getStatusCode());

        var captor = ArgumentCaptor.forClass(GetAuditTrailsQuery.class);
        verify(queryService).handle(captor.capture());
        assertNull(captor.getValue().organizationId());
    }
}
