package com.test.backend.iam.interfaces.rest;

import com.test.backend.iam.application.internal.outboundservices.hashing.HashingService;
import com.test.backend.iam.application.internal.security.AccountProtectionService;
import com.test.backend.iam.application.internal.security.SecurityEventPublisher;
import com.test.backend.iam.application.internal.security.SessionAuditService;
import com.test.backend.iam.application.internal.security.TwoFactorService;
import com.test.backend.iam.domain.model.aggregates.User;
import com.test.backend.iam.infrastructure.persistence.jpa.repositories.UserRepository;
import com.test.backend.iam.infrastructure.tokens.jwt.BearerTokenService;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;

@RestController
@RequestMapping(value = "/api/v1/security", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Security", description = "2FA, Session Audit & Account Protection Endpoints")
public class SecurityController {

    private final UserRepository userRepository;
    private final HashingService hashingService;
    private final TwoFactorService twoFactorService;
    private final SessionAuditService sessionAuditService;
    private final AccountProtectionService accountProtectionService;
    private final SecurityEventPublisher securityEventPublisher;
    private final BearerTokenService tokenService;

    public SecurityController(UserRepository userRepository,
                              HashingService hashingService,
                              TwoFactorService twoFactorService,
                              SessionAuditService sessionAuditService,
                              AccountProtectionService accountProtectionService,
                              SecurityEventPublisher securityEventPublisher,
                              BearerTokenService tokenService) {
        this.userRepository = userRepository;
        this.hashingService = hashingService;
        this.twoFactorService = twoFactorService;
        this.sessionAuditService = sessionAuditService;
        this.accountProtectionService = accountProtectionService;
        this.securityEventPublisher = securityEventPublisher;
        this.tokenService = tokenService;
    }

    @GetMapping("/status")
    @Operation(summary = "Get security status", description = "Returns 2FA, password expiration and lockout status")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Security status returned"),
            @ApiResponse(responseCode = "401", description = "Unauthorized", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResource.class))),
            @ApiResponse(responseCode = "429", description = "Too many requests", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResource.class))),
            @ApiResponse(responseCode = "500", description = "Internal server error", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResource.class)))
    })
    public ResponseEntity<?> getStatus(HttpServletRequest httpRequest) {
        var userOpt = resolveCurrentUser();
        if (userOpt.isEmpty()) {
            return unauthorized(httpRequest);
        }
        var user = userOpt.get();
        boolean passwordExpired = accountProtectionService.isAtRisk(user);
        int activeSessionsCount = sessionAuditService.listActiveSessions(user.getId()).size();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("twoFactorEnabled", user.isTwoFactorEnabled());
        body.put("atRisk", passwordExpired);
        body.put("passwordExpired", passwordExpired);
        body.put("securityStatus", passwordExpired ? "AT_RISK" : "SECURE");
        body.put("failedAttempts", user.getFailedAttempts());
        body.put("lockedUntil", user.getLockedUntil());
        body.put("activeSessionsCount", activeSessionsCount);
        return ResponseEntity.ok(body);
    }

    @PostMapping("/2fa/setup")
    @Operation(summary = "Setup 2FA", description = "Generates a TOTP secret and otpauth URI")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "2FA secret generated"),
            @ApiResponse(responseCode = "401", description = "Unauthorized", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResource.class))),
            @ApiResponse(responseCode = "500", description = "Internal server error", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResource.class)))
    })
    public ResponseEntity<?> setupTwoFactor(HttpServletRequest httpRequest) {
        var userOpt = resolveCurrentUser();
        if (userOpt.isEmpty()) {
            return unauthorized(httpRequest);
        }
        var user = userOpt.get();
        String secret = twoFactorService.generateSecret();
        user.setTwoFactorSecret(secret);
        userRepository.save(user);
        String uri = twoFactorService.buildOtpAuthUri(user.getEmail(), secret);
        return ResponseEntity.ok(Map.of("secret", secret, "otpauthUri", uri));
    }

    @PostMapping("/2fa/enable")
    @Operation(summary = "Enable 2FA", description = "Verifies TOTP code and enables 2FA")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "2FA enabled"),
            @ApiResponse(responseCode = "400", description = "Invalid verification code", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResource.class))),
            @ApiResponse(responseCode = "401", description = "Unauthorized", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResource.class)))
    })
    public ResponseEntity<?> enableTwoFactor(@RequestBody CodeRequest request, HttpServletRequest httpRequest) {
        var userOpt = resolveCurrentUser();
        if (userOpt.isEmpty()) {
            return unauthorized(httpRequest);
        }
        var user = userOpt.get();
        if (user.getTwoFactorSecret() == null || request == null
                || !twoFactorService.verifyTotp(user.getTwoFactorSecret(), request.code())) {
            return apiError(HttpStatus.BAD_REQUEST, "Invalid verification code", httpRequest);
        }
        List<String> backupCodes = twoFactorService.generateBackupCodes();
        user.setTwoFactorEnabled(true);
        user.setBackupCodesHash(twoFactorService.hashBackupCodes(backupCodes));
        userRepository.save(user);
        return ResponseEntity.ok(Map.of("enabled", true, "backupCodes", backupCodes));
    }

    @PostMapping("/2fa/disable")
    @Operation(summary = "Disable 2FA", description = "Disables 2FA using password or verification code")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "2FA disabled"),
            @ApiResponse(responseCode = "400", description = "Missing or invalid password/code", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResource.class))),
            @ApiResponse(responseCode = "401", description = "Unauthorized", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResource.class)))
    })
    public ResponseEntity<?> disableTwoFactor(@RequestBody DisableTwoFactorRequest request, HttpServletRequest httpRequest) {
        var userOpt = resolveCurrentUser();
        if (userOpt.isEmpty()) {
            return unauthorized(httpRequest);
        }
        var user = userOpt.get();
        boolean hasPassword = request != null && request.password() != null && !request.password().isBlank();
        boolean hasCode = request != null && request.code() != null && !request.code().isBlank();
        if (!hasPassword && !hasCode) {
            return apiError(HttpStatus.BAD_REQUEST, "Password or verification code is required", httpRequest);
        }
        if (hasPassword && !hashingService.matches(request.password(), user.getPassword())) {
            return apiError(HttpStatus.BAD_REQUEST, "Invalid password", httpRequest);
        }
        if (hasCode && user.isTwoFactorEnabled()) {
            boolean validTotp = twoFactorService.verifyTotp(user.getTwoFactorSecret(), request.code());
            boolean validBackup = !validTotp && twoFactorService.verifyAndConsumeBackupCode(user, request.code());
            if (!validTotp && !validBackup) {
                return apiError(HttpStatus.BAD_REQUEST, "Invalid verification code", httpRequest);
            }
        }
        user.setTwoFactorEnabled(false);
        user.setTwoFactorSecret(null);
        user.setBackupCodesHash(null);
        userRepository.save(user);
        return ResponseEntity.ok(Map.of("enabled", false));
    }

    @PostMapping("/2fa/backup-codes")
    @Operation(summary = "Regenerate backup codes", description = "Generates new 2FA backup codes")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Backup codes regenerated"),
            @ApiResponse(responseCode = "400", description = "2FA is not enabled", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResource.class))),
            @ApiResponse(responseCode = "401", description = "Unauthorized", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResource.class)))
    })
    public ResponseEntity<?> regenerateBackupCodes(HttpServletRequest httpRequest) {
        var userOpt = resolveCurrentUser();
        if (userOpt.isEmpty()) {
            return unauthorized(httpRequest);
        }
        var user = userOpt.get();
        if (!user.isTwoFactorEnabled()) {
            return apiError(HttpStatus.BAD_REQUEST, "Two-factor authentication is not enabled", httpRequest);
        }
        List<String> backupCodes = twoFactorService.generateBackupCodes();
        user.setBackupCodesHash(twoFactorService.hashBackupCodes(backupCodes));
        userRepository.save(user);
        return ResponseEntity.ok(Map.of("backupCodes", backupCodes));
    }

    @GetMapping("/sessions")
    @Operation(summary = "List active sessions", description = "Returns non-revoked active sessions for the current user")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Active sessions listed"),
            @ApiResponse(responseCode = "401", description = "Unauthorized", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResource.class)))
    })
    public ResponseEntity<?> listSessions(HttpServletRequest request) {
        var userOpt = resolveCurrentUser();
        if (userOpt.isEmpty()) {
            return unauthorized(request);
        }
        String currentSessionId = resolveCurrentSessionId(request);
        var sessions = sessionAuditService.listActiveSessions(userOpt.get().getId()).stream()
                .map(s -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("sessionId", s.getSessionId());
                    item.put("ipAddress", s.getIpAddress());
                    item.put("userAgent", s.getUserAgent());
                    item.put("location", s.getLocation());
                    item.put("createdAt", s.getCreatedAt());
                    item.put("lastActivityAt", s.getLastActivityAt());
                    item.put("current", s.getSessionId().equals(currentSessionId));
                    return item;
                })
                .toList();
        return ResponseEntity.ok(sessions);
    }

    @DeleteMapping("/sessions/{sessionId}")
    @Operation(summary = "Revoke session", description = "Remotely revokes an active session")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "Session revoked"),
            @ApiResponse(responseCode = "401", description = "Unauthorized", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResource.class))),
            @ApiResponse(responseCode = "404", description = "Session not found", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResource.class)))
    })
    public ResponseEntity<?> revokeSession(@PathVariable String sessionId, HttpServletRequest request) {
        var userOpt = resolveCurrentUser();
        if (userOpt.isEmpty()) {
            return unauthorized(request);
        }
        var user = userOpt.get();
        var revokedOpt = sessionAuditService.revokeSession(sessionId, user.getId());
        if (revokedOpt.isEmpty()) {
            return apiError(HttpStatus.NOT_FOUND, "Session not found", request);
        }
        var session = revokedOpt.get();
        Long organizationId = RequestIdentity.currentWorkspaceId().orElse(session.getOrganizationId());
        securityEventPublisher.publishSessionRevoked(
                user.getEmail(),
                organizationId,
                extractClientIp(request),
                "Session revoked: " + sessionId
        );
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/sessions/{sessionId}/active")
    public ResponseEntity<Map<String, Boolean>> isSessionActive(@PathVariable String sessionId) {
        return ResponseEntity.ok(Map.of("active", sessionAuditService.isSessionActive(sessionId)));
    }

    private static ResponseEntity<ApiErrorResource> unauthorized(HttpServletRequest request) {
        return apiError(HttpStatus.UNAUTHORIZED, "Unauthorized", request);
    }

    private static ResponseEntity<ApiErrorResource> apiError(HttpStatus status, String message, HttpServletRequest request) {
        String path = request != null ? request.getRequestURI() : "";
        return ResponseEntity.status(status)
                .body(new ApiErrorResource(status.value(), status.getReasonPhrase(), message, path, Instant.now()));
    }

    private Optional<User> resolveCurrentUser() {
        var emailOpt = RequestIdentity.currentUserEmail();
        if (emailOpt.isEmpty()) {
            var auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.isAuthenticated() && !"anonymousUser".equals(auth.getName())) {
                emailOpt = Optional.of(auth.getName());
            }
        }
        return emailOpt.flatMap(userRepository::findByEmail);
    }

    private String resolveCurrentSessionId(HttpServletRequest request) {
        String fromHeader = RequestIdentity.sessionId();
        if (fromHeader != null && !fromHeader.isBlank()) {
            return fromHeader;
        }
        if (request == null) {
            return null;
        }
        String token = tokenService.getBearerTokenFrom(request);
        return token != null ? tokenService.getSessionIdFromToken(token) : null;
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

    public record CodeRequest(String code) {
    }

    public record DisableTwoFactorRequest(String password, String code) {
    }
}
