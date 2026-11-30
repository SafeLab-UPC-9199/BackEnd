package com.test.backend.iam.interfaces.rest;

import com.test.backend.iam.domain.services.UserCommandService;
import com.test.backend.shared.application.CurrentWorkspaceService;
import com.test.backend.shared.interfaces.rest.resources.ApiErrorResource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthenticationControllerTest {

    @Mock
    private UserCommandService userCommandService;

    @Mock
    private CurrentWorkspaceService currentWorkspaceService;

    @InjectMocks
    private AuthenticationController controller;

    @Test
    @DisplayName("DELETE /clean-test-users returns 403 ApiErrorResource for non-administrators (QAS-05)")
    void cleanTestUsers_ShouldReturnForbidden_ForNonAdmin() {
        when(currentWorkspaceService.isCurrentUserAdmin()).thenReturn(false);

        var response = controller.cleanTestUsers(new MockHttpServletRequest("DELETE", "/api/v1/authentication/clean-test-users"));

        assertEquals(403, response.getStatusCode().value());
        assertInstanceOf(ApiErrorResource.class, response.getBody());
        verify(userCommandService, never()).handleCleanTestUsers();
    }

    @Test
    @DisplayName("DELETE /clean-test-users succeeds for administrators (admin bypass preserved)")
    void cleanTestUsers_ShouldSucceed_WhenAdmin() {
        when(currentWorkspaceService.isCurrentUserAdmin()).thenReturn(true);

        var response = controller.cleanTestUsers(new MockHttpServletRequest("DELETE", "/api/v1/authentication/clean-test-users"));

        assertEquals(200, response.getStatusCode().value());
        verify(userCommandService).handleCleanTestUsers();
    }
}
