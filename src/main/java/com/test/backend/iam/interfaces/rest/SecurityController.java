package com.test.backend.iam.interfaces.rest;

import com.test.backend.iam.application.internal.outboundservices.hashing.HashingService;
import com.test.backend.iam.application.internal.security.AccountProtectionService;
import com.test.backend.iam.application.internal.security.SecurityAuditService;
import com.test.backend.iam.application.internal.security.SessionAuditService;
import com.test.backend.iam.application.internal.security.TwoFactorService;
import com.test.backend.iam.domain.model.aggregates.User;
import com.test.backend.iam.infrastructure.persistence.jpa.repositories.UserRepository;
import com.test.backend.iam.infrastructure.tokens.jwt.BearerTokenService;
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

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@RestController
@RequestMapping(value = "/api/v1/security", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Security", description = "2FA, Session Audit & Account Protection Endpoints")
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
public class SecurityController {

    private final UserRepository userRepository;
    private final HashingService hashingService;
    private final TwoFactorService twoFactorService;
    private final SessionAuditService sessionAuditService;
    private final AccountProtectionService accountProtectionService;
    private final SecurityAuditService securityAuditService;
    private final CurrentWorkspaceService currentWorkspaceService;
    private final BearerTokenService tokenService;

    public SecurityController(UserRepository userRepository,
                              HashingService hashingService,
                              TwoFactorService twoFactorService,
                              SessionAuditService sessionAuditService,
                              AccountProtectionService accountProtectionService,
                              SecurityAuditService securityAuditService,
                              CurrentWorkspaceService currentWorkspaceService,
                              BearerTokenService tokenService) {
        this.userRepository = userRepository;
        this.hashingService = hashingService;
        this.twoFactorService = twoFactorService;
        this.sessionAuditService = sessionAuditService;
        this.accountProtectionService = accountProtectionService;
        this.securityAuditService = securityAuditService;
        this.currentWorkspaceService = currentWorkspaceService;
        this.tokenService = tokenService;
    }

    @GetMapping("/status")
    @Operation(summary = "Get security status")
    public ResponseEntity<?> getStatus(HttpServletRequest httpRequest) {
        var userOpt = resolveCurrentUser();
        if (userOpt.isEmpty()) {
            return ApiErrorResource.response(HttpStatus.UNAUTHORIZED, "Authentication required", httpRequest);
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
    @Operation(summary = "Generate TOTP secret and otpauth URI")
    public ResponseEntity<?> setupTwoFactor(HttpServletRequest httpRequest) {
        var userOpt = resolveCurrentUser();
        if (userOpt.isEmpty()) {
            return ApiErrorResource.response(HttpStatus.UNAUTHORIZED, "Authentication required", httpRequest);
        }
        var user = userOpt.get();
        String secret = twoFactorService.generateSecret();
        user.setTwoFactorSecret(secret);
        userRepository.save(user);
        String uri = twoFactorService.buildOtpAuthUri(user.getEmail(), secret);
        return ResponseEntity.ok(Map.of("secret", secret, "otpauthUri", uri));
    }

    @PostMapping("/2fa/enable")
    @Operation(summary = "Verify TOTP code and enable 2FA")
    public ResponseEntity<?> enableTwoFactor(@RequestBody CodeRequest request, HttpServletRequest httpRequest) {
        var userOpt = resolveCurrentUser();
        if (userOpt.isEmpty()) {
            return ApiErrorResource.response(HttpStatus.UNAUTHORIZED, "Authentication required", httpRequest);
        }
        var user = userOpt.get();
        if (user.getTwoFactorSecret() == null || request == null
                || !twoFactorService.verifyTotp(user.getTwoFactorSecret(), request.code())) {
            return ApiErrorResource.response(HttpStatus.BAD_REQUEST, "Invalid verification code", httpRequest);
        }
        List<String> backupCodes = twoFactorService.generateBackupCodes();
        user.setTwoFactorEnabled(true);
        user.setBackupCodesHash(twoFactorService.hashBackupCodes(backupCodes));
        userRepository.save(user);
        return ResponseEntity.ok(Map.of("enabled", true, "backupCodes", backupCodes));
    }

    @PostMapping("/2fa/disable")
    @Operation(summary = "Disable 2FA with password or verification code")
    public ResponseEntity<?> disableTwoFactor(@RequestBody DisableTwoFactorRequest request, HttpServletRequest httpRequest) {
        var userOpt = resolveCurrentUser();
        if (userOpt.isEmpty()) {
            return ApiErrorResource.response(HttpStatus.UNAUTHORIZED, "Authentication required", httpRequest);
        }
        var user = userOpt.get();
        boolean hasPassword = request != null && request.password() != null && !request.password().isBlank();
        boolean hasCode = request != null && request.code() != null && !request.code().isBlank();
        if (!hasPassword && !hasCode) {
            return ApiErrorResource.response(HttpStatus.BAD_REQUEST, "Password or verification code is required", httpRequest);
        }
        if (hasPassword && !hashingService.matches(request.password(), user.getPassword())) {
            return ApiErrorResource.response(HttpStatus.BAD_REQUEST, "Invalid password", httpRequest);
        }
        if (hasCode && user.isTwoFactorEnabled()) {
            boolean validTotp = twoFactorService.verifyTotp(user.getTwoFactorSecret(), request.code());
            boolean validBackup = !validTotp && twoFactorService.verifyAndConsumeBackupCode(user, request.code());
            if (!validTotp && !validBackup) {
                return ApiErrorResource.response(HttpStatus.BAD_REQUEST, "Invalid verification code", httpRequest);
            }
        }
        user.setTwoFactorEnabled(false);
        user.setTwoFactorSecret(null);
        user.setBackupCodesHash(null);
        userRepository.save(user);
        return ResponseEntity.ok(Map.of("enabled", false));
    }

    @PostMapping("/2fa/backup-codes")
    @Operation(summary = "Regenerate 2FA backup codes")
    public ResponseEntity<?> regenerateBackupCodes(HttpServletRequest httpRequest) {
        var userOpt = resolveCurrentUser();
        if (userOpt.isEmpty()) {
            return ApiErrorResource.response(HttpStatus.UNAUTHORIZED, "Authentication required", httpRequest);
        }
        var user = userOpt.get();
        if (!user.isTwoFactorEnabled()) {
            return ApiErrorResource.response(HttpStatus.BAD_REQUEST, "Two-factor authentication is not enabled", httpRequest);
        }
        List<String> backupCodes = twoFactorService.generateBackupCodes();
        user.setBackupCodesHash(twoFactorService.hashBackupCodes(backupCodes));
        userRepository.save(user);
        return ResponseEntity.ok(Map.of("backupCodes", backupCodes));
    }

    @GetMapping("/sessions")
    @Operation(summary = "List active user sessions")
    public ResponseEntity<?> listSessions(HttpServletRequest request) {
        var userOpt = resolveCurrentUser();
        if (userOpt.isEmpty()) {
            return ApiErrorResource.response(HttpStatus.UNAUTHORIZED, "Authentication required", request);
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
    @Operation(summary = "Revoke an active session")
    public ResponseEntity<?> revokeSession(@PathVariable String sessionId, HttpServletRequest request) {
        var userOpt = resolveCurrentUser();
        if (userOpt.isEmpty()) {
            return ApiErrorResource.response(HttpStatus.UNAUTHORIZED, "Authentication required", request);
        }
        var user = userOpt.get();
        var revokedOpt = sessionAuditService.revokeSession(
                sessionId, user.getId(), currentWorkspaceService.isCurrentUserAdmin());
        if (revokedOpt.isEmpty()) {
            return ApiErrorResource.response(HttpStatus.NOT_FOUND, "Session not found", request);
        }
        var session = revokedOpt.get();
        Long organizationId = currentWorkspaceService.getCurrentWorkspaceId().orElse(session.getOrganizationId());
        securityAuditService.record(
                "security.session.revoked",
                user.getEmail(),
                organizationId,
                extractClientIp(request),
                "Session revoked: " + sessionId
        );
        return ResponseEntity.noContent().build();
    }

    private Optional<User> resolveCurrentUser() {
        var emailOpt = currentWorkspaceService.getCurrentUserEmail();
        if (emailOpt.isEmpty()) {
            var auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.isAuthenticated() && !"anonymousUser".equals(auth.getName())) {
                emailOpt = Optional.of(auth.getName());
            }
        }
        return emailOpt.flatMap(userRepository::findByEmail);
    }

    private String resolveCurrentSessionId(HttpServletRequest request) {
        if (request == null) {
            return null;
        }
        Object attr = request.getAttribute("sessionId");
        if (attr instanceof String s && !s.isBlank()) {
            return s;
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
