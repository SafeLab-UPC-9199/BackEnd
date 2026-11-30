package com.test.backend.iam.interfaces.rest;

import com.test.backend.iam.domain.model.aggregates.User;
import com.test.backend.iam.domain.model.commands.SignInCommand;
import com.test.backend.iam.domain.model.commands.SignUpCommand;
import com.test.backend.iam.domain.model.entities.Role;
import com.test.backend.iam.domain.model.exceptions.UserAlreadyExistsException;
import com.test.backend.iam.domain.model.exceptions.UserNotConfirmedException;
import com.test.backend.iam.domain.model.valueobjects.Roles;
import com.test.backend.iam.domain.services.UserCommandService;
import com.test.backend.iam.interfaces.rest.resources.SignInResource;
import com.test.backend.iam.interfaces.rest.resources.SignUpResource;
import com.test.backend.iam.interfaces.rest.resources.UserResource;
import com.test.backend.shared.application.CurrentWorkspaceService;
import com.test.backend.shared.interfaces.rest.resources.ApiErrorResource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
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

    @Test
    @DisplayName("POST /sign-up returns 201 UserResource with confirmed=true in direct mode")
    void signUp_ShouldReturnCreatedWithConfirmedTrue() {
        var user = new User("direct@safelab.pe", "encoded", "Direct User", List.of(new Role(Roles.ROLE_USER)));
        user.setConfirmed(true);
        when(userCommandService.handle(any(SignUpCommand.class))).thenReturn(Optional.of(user));

        var response = controller.signUp(
                new SignUpResource("direct@safelab.pe", "Password123!", "Direct User", List.of("ROLE_USER")),
                new MockHttpServletRequest("POST", "/api/v1/authentication/sign-up"));

        assertEquals(201, response.getStatusCode().value());
        var body = assertInstanceOf(UserResource.class, response.getBody());
        assertEquals("direct@safelab.pe", body.email());
        assertTrue(body.confirmed());
    }

    @Test
    @DisplayName("POST /sign-up returns 201 UserResource with confirmed=false in strict mode")
    void signUp_ShouldReturnCreatedWithConfirmedFalse() {
        var user = new User("strict@safelab.pe", "encoded", "Strict User", List.of(new Role(Roles.ROLE_USER)));
        user.setConfirmed(false);
        when(userCommandService.handle(any(SignUpCommand.class))).thenReturn(Optional.of(user));

        var response = controller.signUp(
                new SignUpResource("strict@safelab.pe", "Password123!", "Strict User", List.of("ROLE_USER")),
                new MockHttpServletRequest("POST", "/api/v1/authentication/sign-up"));

        assertEquals(201, response.getStatusCode().value());
        var body = assertInstanceOf(UserResource.class, response.getBody());
        assertFalse(body.confirmed());
    }

    @Test
    @DisplayName("POST /sign-up returns 409 forwarding UserAlreadyExistsException message")
    void signUp_ShouldReturnConflictWithExceptionMessage() {
        when(userCommandService.handle(any(SignUpCommand.class)))
                .thenThrow(new UserAlreadyExistsException("This email is already registered. Please sign in instead."));

        var response = controller.signUp(
                new SignUpResource("dup@safelab.pe", "Password123!", "Dup User", List.of("ROLE_USER")),
                new MockHttpServletRequest("POST", "/api/v1/authentication/sign-up"));

        assertEquals(409, response.getStatusCode().value());
        var err = assertInstanceOf(ApiErrorResource.class, response.getBody());
        assertEquals("This email is already registered. Please sign in instead.", err.message());
    }

    @Test
    @DisplayName("POST /sign-in returns 401 when UserNotConfirmedException is thrown in strict mode")
    void signIn_ShouldReturnUnauthorized_WhenUserNotConfirmed() {
        when(userCommandService.handle(any(SignInCommand.class)))
                .thenThrow(new UserNotConfirmedException("User account is not confirmed"));

        var response = controller.signIn(
                new SignInResource("unconfirmed@safelab.pe", "Password123!", null, null),
                new MockHttpServletRequest("POST", "/api/v1/authentication/sign-in"));

        assertEquals(401, response.getStatusCode().value());
        var err = assertInstanceOf(ApiErrorResource.class, response.getBody());
        assertEquals("User account is not confirmed", err.message());
    }
}
