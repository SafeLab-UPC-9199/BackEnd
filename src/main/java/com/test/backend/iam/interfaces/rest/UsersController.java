package com.test.backend.iam.interfaces.rest;

import com.test.backend.iam.domain.model.queries.GetAllUsersQuery;
import com.test.backend.iam.domain.model.queries.GetUserByIdQuery;
import com.test.backend.iam.domain.services.UserQueryService;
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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(value = "/api/v1/users", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Users", description = "User Management Endpoints")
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
public class UsersController {

    private final UserQueryService userQueryService;
    private final CurrentWorkspaceService currentWorkspaceService;

    public UsersController(UserQueryService userQueryService, CurrentWorkspaceService currentWorkspaceService) {
        this.userQueryService = userQueryService;
        this.currentWorkspaceService = currentWorkspaceService;
    }

    @GetMapping
    @Operation(summary = "Get All Users", description = "Retrieves a list of all registered users")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Registered users retrieved successfully")
    })
    public ResponseEntity<?> getAllUsers(HttpServletRequest request) {
        if (!currentWorkspaceService.isCurrentUserAdmin()) {
            return ApiErrorResource.response(HttpStatus.FORBIDDEN, "Admin privileges required", request);
        }
        var users = userQueryService.handle(new GetAllUsersQuery());
        var userResources = users.stream()
                .map(UserResourceFromEntityAssembler::toResourceFromEntity)
                .toList();
        return ResponseEntity.ok(userResources);
    }

    @GetMapping("/{userId}")
    @Operation(summary = "Get User By ID", description = "Retrieves a registered user by their ID")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "User retrieved successfully")
    })
    public ResponseEntity<?> getUserById(@PathVariable Long userId, HttpServletRequest request) {
        if (!currentWorkspaceService.isCurrentUserAdmin()) {
            return ApiErrorResource.response(HttpStatus.FORBIDDEN, "Admin privileges required", request);
        }
        var user = userQueryService.handle(new GetUserByIdQuery(userId));
        if (user.isEmpty()) {
            return ApiErrorResource.response(HttpStatus.NOT_FOUND, "User not found", request);
        }
        return ResponseEntity.ok(UserResourceFromEntityAssembler.toResourceFromEntity(user.get()));
    }
}
