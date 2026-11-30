package com.test.backend.iam.interfaces.rest;

import com.test.backend.iam.domain.model.commands.ConfirmAccountCommand;
import com.test.backend.iam.domain.model.commands.ResendConfirmationCodeCommand;
import com.test.backend.iam.domain.model.commands.UpdatePasswordCommand;
import com.test.backend.iam.domain.model.exceptions.AccountLockedException;
import com.test.backend.iam.domain.model.exceptions.InvalidTwoFactorCodeException;
import com.test.backend.iam.domain.model.exceptions.UserAlreadyExistsException;
import com.test.backend.iam.domain.model.exceptions.UserNotConfirmedException;
import com.test.backend.iam.domain.services.UserCommandService;
import com.test.backend.iam.interfaces.rest.resources.*;
import com.test.backend.iam.interfaces.rest.transform.AuthenticatedUserResourceFromEntityAssembler;
import com.test.backend.iam.interfaces.rest.transform.SignInCommandFromResourceAssembler;
import com.test.backend.iam.interfaces.rest.transform.SignUpCommandFromResourceAssembler;
import com.test.backend.iam.interfaces.rest.transform.UserResourceFromEntityAssembler;
import com.test.backend.shared.application.CurrentWorkspaceService;
import com.test.backend.shared.interfaces.rest.resources.ApiErrorResource;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.regex.Pattern;

@RestController
@RequestMapping(value = "/api/v1/authentication", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Authentication", description = "Authentication Endpoints")
@ApiResponses(value = {
        @ApiResponse(responseCode = "400", description = "Bad Request", content = @Content(schema = @Schema(implementation = ApiErrorResource.class))),
        @ApiResponse(responseCode = "401", description = "Unauthorized", content = @Content(schema = @Schema(implementation = ApiErrorResource.class))),
        @ApiResponse(responseCode = "403", description = "Forbidden", content = @Content(schema = @Schema(implementation = ApiErrorResource.class))),
        @ApiResponse(responseCode = "404", description = "Not Found", content = @Content(schema = @Schema(implementation = ApiErrorResource.class))),
        @ApiResponse(responseCode = "409", description = "Conflict", content = @Content(schema = @Schema(implementation = ApiErrorResource.class))),
        @ApiResponse(responseCode = "423", description = "Locked", content = @Content(schema = @Schema(implementation = ApiErrorResource.class))),
        @ApiResponse(responseCode = "429", description = "Too Many Requests", content = @Content(schema = @Schema(implementation = ApiErrorResource.class))),
        @ApiResponse(responseCode = "500", description = "Internal Server Error", content = @Content(schema = @Schema(implementation = ApiErrorResource.class)))
})
public class AuthenticationController {

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");

    private final UserCommandService userCommandService;
    private final CurrentWorkspaceService currentWorkspaceService;

    public AuthenticationController(UserCommandService userCommandService,
                                    CurrentWorkspaceService currentWorkspaceService) {
        this.userCommandService = userCommandService;
        this.currentWorkspaceService = currentWorkspaceService;
    }

    private boolean isValidEmail(String email) {
        return email != null && EMAIL_PATTERN.matcher(email.trim()).matches();
    }

    private String extractClientIp(HttpServletRequest request) {
        if (request == null) {
            return "unknown";
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr() != null ? request.getRemoteAddr() : "unknown";
    }

    @PostMapping("/sign-in")
    @Operation(summary = "Sign In", description = "Authenticates a user and returns a token")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Credentials verified successfully",
                    content = @Content(mediaType = "application/json", schema = @Schema(implementation = AuthenticatedUserResource.class)))
    })
    public ResponseEntity<?> signIn(@RequestBody SignInResource signInResource, HttpServletRequest request) {
        if (signInResource == null || signInResource.email() == null || signInResource.email().isBlank()
                || signInResource.password() == null || signInResource.password().isBlank()
                || !isValidEmail(signInResource.email())) {
            return ApiErrorResource.response(HttpStatus.BAD_REQUEST,
                    "Required fields missing or invalid institutional email syntax", request);
        }

        try {
            var signInCommand = SignInCommandFromResourceAssembler.toCommandFromResource(
                    signInResource,
                    extractClientIp(request),
                    request != null ? request.getHeader("User-Agent") : null,
                    request != null ? request.getHeader("X-Geo-Location") : null
            );
            var authenticatedUser = userCommandService.handle(signInCommand);
            if (authenticatedUser.isEmpty()) {
                return ApiErrorResource.response(HttpStatus.UNAUTHORIZED,
                        "Incorrect password or unconfirmed account in email service", request);
            }
            return ResponseEntity.ok(AuthenticatedUserResourceFromEntityAssembler.toResourceFromEntity(authenticatedUser.get()));
        } catch (AccountLockedException e) {
            return ApiErrorResource.response(HttpStatus.LOCKED, e.getMessage(), request);
        } catch (InvalidTwoFactorCodeException e) {
            return ApiErrorResource.response(HttpStatus.UNAUTHORIZED, e.getMessage(), request);
        } catch (UserNotConfirmedException e) {
            return ApiErrorResource.response(HttpStatus.UNAUTHORIZED, "User account is not confirmed", request);
        }
    }

    @PostMapping("/sign-up")
    @Operation(summary = "Sign Up", description = "Registers a new user in the platform")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "User registered successfully")
    })
    public ResponseEntity<?> signUp(@RequestBody SignUpResource signUpResource, HttpServletRequest request) {
        if (signUpResource == null || signUpResource.email() == null || signUpResource.email().isBlank()
                || signUpResource.password() == null || signUpResource.password().isBlank()
                || signUpResource.fullName() == null || signUpResource.fullName().isBlank()
                || !isValidEmail(signUpResource.email())) {
            return ApiErrorResource.response(HttpStatus.BAD_REQUEST,
                    "Required fields missing or invalid institutional email syntax", request);
        }

        try {
            var signUpCommand = SignUpCommandFromResourceAssembler.toCommandFromResource(signUpResource);
            var user = userCommandService.handle(signUpCommand);
            if (user.isEmpty()) {
                return ApiErrorResource.response(HttpStatus.BAD_REQUEST, "Unable to register user", request);
            }
            return ResponseEntity.status(HttpStatus.CREATED).body(UserResourceFromEntityAssembler.toResourceFromEntity(user.get()));
        } catch (UserAlreadyExistsException e) {
            String message = (e.getMessage() != null && !e.getMessage().isBlank())
                    ? e.getMessage()
                    : "Attempt to register with an already existing username or email in database";
            return ApiErrorResource.response(HttpStatus.CONFLICT, message, request);
        } catch (RuntimeException e) {
            return ApiErrorResource.response(HttpStatus.BAD_REQUEST, e.getMessage(), request);
        }
    }

    @PostMapping("/confirm-account")
    @Operation(summary = "Confirm Account", description = "Confirms a user account using the verification code sent by email")
    public ResponseEntity<?> confirmAccount(@RequestBody ConfirmAccountResource confirmAccountResource,
                                            HttpServletRequest request) {
        if (confirmAccountResource == null || confirmAccountResource.email() == null || confirmAccountResource.email().isBlank()
                || confirmAccountResource.code() == null || confirmAccountResource.code().isBlank()) {
            return ApiErrorResource.response(HttpStatus.BAD_REQUEST, "Email and confirmation code are required", request);
        }
        var command = new ConfirmAccountCommand(confirmAccountResource.email(), confirmAccountResource.code());
        if (!userCommandService.handle(command)) {
            return ApiErrorResource.response(HttpStatus.BAD_REQUEST, "Invalid confirmation code or email", request);
        }
        return ResponseEntity.ok().build();
    }

    @PostMapping("/resend-code")
    @Operation(summary = "Resend Code", description = "Resends the account verification code via email")
    public ResponseEntity<?> resendCode(@RequestBody ResendCodeResource resendCodeResource, HttpServletRequest request) {
        if (resendCodeResource == null || resendCodeResource.email() == null || resendCodeResource.email().isBlank()) {
            return ApiErrorResource.response(HttpStatus.BAD_REQUEST, "Email is required", request);
        }
        var command = new ResendConfirmationCodeCommand(resendCodeResource.email());
        if (!userCommandService.handle(command)) {
            return ApiErrorResource.response(HttpStatus.BAD_REQUEST, "Unable to resend confirmation code", request);
        }
        return ResponseEntity.ok().build();
    }

    @DeleteMapping("/clean-test-users")
    @Operation(summary = "Clean Test Users", description = "Deletes all registered test users and their profiles, keeping only the default administrator.")
    public ResponseEntity<?> cleanTestUsers(HttpServletRequest request) {
        if (!currentWorkspaceService.isCurrentUserAdmin()) {
            return ApiErrorResource.response(HttpStatus.FORBIDDEN, "Admin privileges required", request);
        }
        userCommandService.handleCleanTestUsers();
        return ResponseEntity.ok().build();
    }

    @PutMapping("/password")
    @Operation(summary = "Update Password", description = "Updates the password of the currently authenticated user")
    public ResponseEntity<?> updatePassword(@RequestBody UpdatePasswordResource resource, HttpServletRequest request) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        String email = (auth != null && auth.isAuthenticated() && !"anonymousUser".equals(auth.getName()))
                ? auth.getName()
                : null;
        if (email == null || email.isBlank()) {
            return ApiErrorResource.response(HttpStatus.UNAUTHORIZED, "Authentication required", request);
        }
        if (resource == null || resource.currentPassword() == null || resource.currentPassword().isBlank()
                || resource.newPassword() == null || resource.newPassword().isBlank()) {
            return ApiErrorResource.response(HttpStatus.BAD_REQUEST, "Current and new passwords are required", request);
        }
        var command = new UpdatePasswordCommand(email, resource.currentPassword(), resource.newPassword());
        if (!userCommandService.handle(command)) {
            return ApiErrorResource.response(HttpStatus.BAD_REQUEST, "Invalid current password", request);
        }
        return ResponseEntity.ok().build();
    }
}
