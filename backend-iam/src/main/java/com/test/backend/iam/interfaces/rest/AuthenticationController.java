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
import com.test.backend.shared.infrastructure.security.RequestIdentity;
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

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

@RestController
@RequestMapping(value = "/api/v1/authentication", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Authentication", description = "Authentication Endpoints")
public class AuthenticationController {

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");

    private final UserCommandService userCommandService;

    public AuthenticationController(UserCommandService userCommandService) {
        this.userCommandService = userCommandService;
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

    private static ApiErrorResource apiError(HttpStatus status, String message, HttpServletRequest request) {
        String path = request != null ? request.getRequestURI() : "";
        return new ApiErrorResource(status.value(), status.getReasonPhrase(), message, path, Instant.now());
    }

    @PostMapping("/sign-in")
    @Operation(summary = "Sign In", description = "Authenticates a user and returns a token")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Credentials verified successfully",
                    content = @Content(mediaType = "application/json", schema = @Schema(implementation = AuthenticatedUserResource.class))),
            @ApiResponse(responseCode = "400", description = "Required fields missing or invalid institutional email syntax",
                    content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResource.class))),
            @ApiResponse(responseCode = "401", description = "Incorrect password, invalid 2FA code, or unconfirmed account",
                    content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResource.class))),
            @ApiResponse(responseCode = "423", description = "Account temporarily locked due to failed attempts",
                    content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResource.class))),
            @ApiResponse(responseCode = "429", description = "Too many requests",
                    content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResource.class))),
            @ApiResponse(responseCode = "500", description = "Internal server error",
                    content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResource.class)))
    })
    public ResponseEntity<?> signIn(@RequestBody SignInResource signInResource, HttpServletRequest request) {
        if (signInResource == null || signInResource.email() == null || signInResource.email().isBlank()
                || signInResource.password() == null || signInResource.password().isBlank()
                || !isValidEmail(signInResource.email())) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(apiError(HttpStatus.BAD_REQUEST, "Required fields missing or invalid institutional email syntax", request));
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
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                        .body(apiError(HttpStatus.UNAUTHORIZED, "Incorrect password or unconfirmed account in email service", request));
            }
            var authenticatedUserResource = AuthenticatedUserResourceFromEntityAssembler.toResourceFromEntity(authenticatedUser.get());
            return ResponseEntity.ok(authenticatedUserResource);
        } catch (AccountLockedException e) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("status", HttpStatus.LOCKED.value());
            body.put("error", HttpStatus.LOCKED.getReasonPhrase());
            body.put("message", e.getMessage());
            body.put("path", request != null ? request.getRequestURI() : "");
            body.put("timestamp", Instant.now());
            body.put("lockedUntil", e.getLockedUntil().toString());
            return ResponseEntity.status(HttpStatus.LOCKED).body(body);
        } catch (InvalidTwoFactorCodeException e) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(apiError(HttpStatus.UNAUTHORIZED, e.getMessage(), request));
        } catch (UserNotConfirmedException e) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(apiError(HttpStatus.UNAUTHORIZED, "Incorrect password or unconfirmed account in email service", request));
        }
    }

    @PostMapping("/sign-up")
    @Operation(summary = "Sign Up", description = "Registers a new user in the platform")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "User registered successfully"),
            @ApiResponse(responseCode = "400", description = "Required fields missing or invalid institutional email syntax",
                    content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResource.class))),
            @ApiResponse(responseCode = "409", description = "Attempt to register with an already existing username or email in database",
                    content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResource.class))),
            @ApiResponse(responseCode = "429", description = "Too many requests",
                    content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResource.class))),
            @ApiResponse(responseCode = "500", description = "Internal server error",
                    content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResource.class)))
    })
    public ResponseEntity<?> signUp(@RequestBody SignUpResource signUpResource, HttpServletRequest request) {
        if (signUpResource == null || signUpResource.email() == null || signUpResource.email().isBlank()
                || signUpResource.password() == null || signUpResource.password().isBlank()
                || signUpResource.fullName() == null || signUpResource.fullName().isBlank()
                || !isValidEmail(signUpResource.email())) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(apiError(HttpStatus.BAD_REQUEST, "Required fields missing or invalid institutional email syntax", request));
        }

        try {
            var signUpCommand = SignUpCommandFromResourceAssembler.toCommandFromResource(signUpResource);
            var user = userCommandService.handle(signUpCommand);
            if (user.isEmpty()) {
                return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                        .body(apiError(HttpStatus.BAD_REQUEST, "Unable to register user", request));
            }
            var userResource = UserResourceFromEntityAssembler.toResourceFromEntity(user.get());
            return ResponseEntity.status(HttpStatus.CREATED).body(userResource);
        } catch (UserAlreadyExistsException e) {
            String message = (e.getMessage() != null && !e.getMessage().isBlank())
                    ? e.getMessage()
                    : "Attempt to register with an already existing username or email in database";
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(apiError(HttpStatus.CONFLICT, message, request));
        } catch (RuntimeException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(apiError(HttpStatus.BAD_REQUEST, e.getMessage(), request));
        }
    }

    @PostMapping("/confirm-account")
    @Operation(summary = "Confirm Account", description = "Confirms a user account using the verification code sent by email")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Account confirmed"),
            @ApiResponse(responseCode = "400", description = "Invalid verification code", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResource.class)))
    })
    public ResponseEntity<?> confirmAccount(@RequestBody ConfirmAccountResource confirmAccountResource, HttpServletRequest request) {
        if (confirmAccountResource == null || confirmAccountResource.email() == null || confirmAccountResource.code() == null) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(apiError(HttpStatus.BAD_REQUEST, "Email and verification code are required", request));
        }
        var command = new ConfirmAccountCommand(confirmAccountResource.email(), confirmAccountResource.code());
        var result = userCommandService.handle(command);
        if (!result) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(apiError(HttpStatus.BAD_REQUEST, "Invalid verification code", request));
        }
        return ResponseEntity.ok().build();
    }

    @PostMapping("/resend-code")
    @Operation(summary = "Resend Code", description = "Resends the account verification code via email")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Verification code resent"),
            @ApiResponse(responseCode = "400", description = "Invalid email or already confirmed", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResource.class)))
    })
    public ResponseEntity<?> resendCode(@RequestBody ResendCodeResource resendCodeResource, HttpServletRequest request) {
        if (resendCodeResource == null || resendCodeResource.email() == null) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(apiError(HttpStatus.BAD_REQUEST, "Email is required", request));
        }
        var command = new ResendConfirmationCodeCommand(resendCodeResource.email());
        var result = userCommandService.handle(command);
        if (!result) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(apiError(HttpStatus.BAD_REQUEST, "Account not found or already confirmed", request));
        }
        return ResponseEntity.ok().build();
    }

    @DeleteMapping("/clean-test-users")
    @Operation(summary = "Clean Test Users", description = "Deletes all registered test users and their profiles, keeping only the default administrator.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Test users deleted"),
            @ApiResponse(responseCode = "401", description = "Unauthorized", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResource.class))),
            @ApiResponse(responseCode = "403", description = "Administrator role required", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResource.class)))
    })
    public ResponseEntity<?> cleanTestUsers(HttpServletRequest request) {
        if (!RequestIdentity.isAdmin()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(apiError(HttpStatus.FORBIDDEN, "Administrator privileges required", request));
        }
        userCommandService.handleCleanTestUsers();
        return ResponseEntity.ok().build();
    }

    @PutMapping("/password")
    @Operation(summary = "Update Password", description = "Updates the password of the currently authenticated user")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Password updated"),
            @ApiResponse(responseCode = "400", description = "Invalid current password", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResource.class))),
            @ApiResponse(responseCode = "401", description = "Unauthorized", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResource.class)))
    })
    public ResponseEntity<?> updatePassword(@RequestBody UpdatePasswordResource resource, HttpServletRequest request) {
        var email = RequestIdentity.currentUserEmail().orElseGet(() -> {
            var auth = SecurityContextHolder.getContext().getAuthentication();
            return auth != null ? auth.getName() : null;
        });
        if (email == null || email.isBlank()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(apiError(HttpStatus.UNAUTHORIZED, "Unauthorized", request));
        }
        var command = new UpdatePasswordCommand(email, resource.currentPassword(), resource.newPassword());
        var result = userCommandService.handle(command);
        if (!result) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(apiError(HttpStatus.BAD_REQUEST, "Invalid current password", request));
        }
        return ResponseEntity.ok().build();
    }
}
