package com.test.backend.compliance.interfaces.rest;

import com.test.backend.compliance.domain.model.queries.GetAuditTrailsQuery;
import com.test.backend.compliance.domain.services.AuditTrailQueryService;
import com.test.backend.compliance.interfaces.rest.transform.AuditTrailResourceFromEntityAssembler;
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
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

@Tag(name = "Audit Trails", description = "Read-only audit log of state transitions and security events")
@RestController
@RequestMapping("/api/v1/audit-trails")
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
public class AuditTrailController {

    private final AuditTrailQueryService auditTrailQueryService;
    private final CurrentWorkspaceService currentWorkspaceService;

    public AuditTrailController(AuditTrailQueryService auditTrailQueryService,
                                CurrentWorkspaceService currentWorkspaceService) {
        this.auditTrailQueryService = auditTrailQueryService;
        this.currentWorkspaceService = currentWorkspaceService;
    }

    @GetMapping
    @Operation(
            summary = "Get audit trail entries",
            description = "Returns audit entries filtered by targetId, action, user, organizationId, and date range (from/to). " +
                    "Non-admin users are restricted to their own workspace."
    )
    public ResponseEntity<?> getAuditTrails(
            @RequestParam(required = false) String targetId,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String user,
            @RequestParam(required = false) Long organizationId,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            HttpServletRequest request
    ) {
        Long effectiveOrgId = organizationId;
        if (!currentWorkspaceService.isCurrentUserAdmin()) {
            var workspaceId = currentWorkspaceService.getCurrentWorkspaceId();
            if (workspaceId.isEmpty() || (organizationId != null && !organizationId.equals(workspaceId.get()))) {
                return ApiErrorResource.response(HttpStatus.FORBIDDEN, "Cross-organization audit access denied", request);
            }
            effectiveOrgId = workspaceId.get();
        }

        var query = new GetAuditTrailsQuery(targetId, action, user, effectiveOrgId, from, to);
        var resources = auditTrailQueryService.handle(query).stream()
                .map(AuditTrailResourceFromEntityAssembler::toResourceFromEntity)
                .toList();
        return ResponseEntity.ok(resources);
    }
}
