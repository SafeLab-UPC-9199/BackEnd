package com.test.backend.automation.interfaces.rest;

import com.test.backend.automation.infrastructure.persistence.jpa.repositories.UserProfileRepository;
import com.test.backend.automation.infrastructure.persistence.jpa.repositories.UserWorkspaceAccessRepository;
import com.test.backend.labs.infrastructure.persistence.jpa.repositories.WorkspaceRepository;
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
import org.springframework.web.bind.annotation.*;

@Tag(name = "Workspaces", description = "Workspaces management API")
@RestController
@RequestMapping("/api/v1/workspaces")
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
public class WorkspaceController {

    private final WorkspaceRepository workspaceRepository;
    private final UserWorkspaceAccessRepository userWorkspaceAccessRepository;
    private final UserProfileRepository userProfileRepository;
    private final CurrentWorkspaceService currentWorkspaceService;

    public WorkspaceController(WorkspaceRepository workspaceRepository,
                               UserWorkspaceAccessRepository userWorkspaceAccessRepository,
                               UserProfileRepository userProfileRepository,
                               CurrentWorkspaceService currentWorkspaceService) {
        this.workspaceRepository = workspaceRepository;
        this.userWorkspaceAccessRepository = userWorkspaceAccessRepository;
        this.userProfileRepository = userProfileRepository;
        this.currentWorkspaceService = currentWorkspaceService;
    }

    public record WorkspaceResource(Long id, String name, String code, String roleName) {}

    @GetMapping("/my-workspaces")
    @Operation(summary = "Get all workspaces the current user has access to")
    public ResponseEntity<?> getMyWorkspaces(HttpServletRequest request) {
        var profileOpt = currentWorkspaceService.getCurrentUserProfile();
        if (profileOpt.isEmpty()) {
            return ApiErrorResource.response(HttpStatus.UNAUTHORIZED, "Authentication required", request);
        }
        var profile = profileOpt.get();
        var accesses = userWorkspaceAccessRepository.findByUserProfileId(profile.getId());
        var resources = accesses.stream()
                .filter(a -> a.getWorkspace() != null)
                .map(a -> new WorkspaceResource(
                        a.getWorkspace().getId(),
                        a.getWorkspace().getName(),
                        a.getWorkspace().getCode(),
                        a.getRole() != null ? a.getRole().getName() : "User"
                ))
                .toList();
        return ResponseEntity.ok(resources);
    }

    @PostMapping("/{workspaceId}/switch")
    @Operation(summary = "Switch the active workspace context of the user")
    public ResponseEntity<?> switchWorkspace(@PathVariable Long workspaceId, HttpServletRequest request) {
        var profileOpt = currentWorkspaceService.getCurrentUserProfile();
        if (profileOpt.isEmpty()) {
            return ApiErrorResource.response(HttpStatus.UNAUTHORIZED, "Authentication required", request);
        }
        var profile = profileOpt.get();
        var accessOpt = userWorkspaceAccessRepository.findByUserProfileIdAndWorkspaceId(profile.getId(), workspaceId);
        if (accessOpt.isEmpty()) {
            return ApiErrorResource.response(HttpStatus.FORBIDDEN, "Access to workspace denied", request);
        }
        var access = accessOpt.get();
        profile.setWorkspaceId(workspaceId);
        if (access.getRole() != null) {
            profile.setRole(access.getRole());
        }
        userProfileRepository.save(profile);
        return ResponseEntity.ok().build();
    }

    @PutMapping("/{workspaceId}")
    @Operation(summary = "Update the workspace name")
    public ResponseEntity<?> updateWorkspace(@PathVariable Long workspaceId,
                                             @RequestBody WorkspaceResource resource,
                                             HttpServletRequest request) {
        var profileOpt = currentWorkspaceService.getCurrentUserProfile();
        if (profileOpt.isEmpty()) {
            return ApiErrorResource.response(HttpStatus.UNAUTHORIZED, "Authentication required", request);
        }
        var profile = profileOpt.get();
        var accessOpt = userWorkspaceAccessRepository.findByUserProfileIdAndWorkspaceId(profile.getId(), workspaceId);
        if (accessOpt.isEmpty() || accessOpt.get().getRole() == null
                || !"Administrator".equalsIgnoreCase(accessOpt.get().getRole().getName())) {
            return ApiErrorResource.response(HttpStatus.FORBIDDEN, "Workspace administrator role required", request);
        }

        var workspaceOpt = workspaceRepository.findById(workspaceId);
        if (workspaceOpt.isEmpty()) {
            return ApiErrorResource.response(HttpStatus.NOT_FOUND, "Workspace not found", request);
        }
        if (resource == null || resource.name() == null || resource.name().isBlank()) {
            return ApiErrorResource.response(HttpStatus.BAD_REQUEST, "Workspace name is required", request);
        }

        var workspace = workspaceOpt.get();
        workspace.setName(resource.name());
        workspaceRepository.save(workspace);

        return ResponseEntity.ok(new WorkspaceResource(
                workspace.getId(),
                workspace.getName(),
                workspace.getCode(),
                accessOpt.get().getRole().getName()
        ));
    }
}
