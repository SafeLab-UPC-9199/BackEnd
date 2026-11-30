package com.test.backend.iam.interfaces.rest;

import com.test.backend.iam.domain.model.queries.GetAllUsersQuery;
import com.test.backend.iam.domain.model.queries.GetUserByIdQuery;
import com.test.backend.iam.domain.services.UserQueryService;
import com.test.backend.iam.interfaces.rest.resources.UserResource;
import com.test.backend.iam.interfaces.rest.transform.UserResourceFromEntityAssembler;
import com.test.backend.shared.infrastructure.security.RequestIdentity;
import com.test.backend.shared.interfaces.rest.resources.ApiErrorResource;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.NoSuchElementException;

@RestController
@RequestMapping(value = "/api/v1/users", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Users", description = "User Management Endpoints")
public class UsersController {

    private final UserQueryService userQueryService;

    public UsersController(UserQueryService userQueryService) {
        this.userQueryService = userQueryService;
    }

    @GetMapping
    @Operation(summary = "Get All Users", description = "Retrieves a list of all registered users")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Registered users retrieved successfully"),
            @ApiResponse(responseCode = "401", description = "Unauthorized", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResource.class))),
            @ApiResponse(responseCode = "403", description = "Administrator role required", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResource.class)))
    })
    public ResponseEntity<List<UserResource>> getAllUsers() {
        requireAdmin();
        var userResources = userQueryService.handle(new GetAllUsersQuery()).stream()
                .map(UserResourceFromEntityAssembler::toResourceFromEntity)
                .toList();
        return ResponseEntity.ok(userResources);
    }

    @GetMapping("/{userId}")
    @Operation(summary = "Get User By ID", description = "Retrieves a registered user by their ID")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "User retrieved successfully"),
            @ApiResponse(responseCode = "401", description = "Unauthorized", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResource.class))),
            @ApiResponse(responseCode = "403", description = "Administrator role required", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResource.class))),
            @ApiResponse(responseCode = "404", description = "User not found", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResource.class)))
    })
    public ResponseEntity<UserResource> getUserById(@PathVariable Long userId) {
        requireAdmin();
        var user = userQueryService.handle(new GetUserByIdQuery(userId))
                .orElseThrow(() -> new NoSuchElementException("User not found"));
        return ResponseEntity.ok(UserResourceFromEntityAssembler.toResourceFromEntity(user));
    }

    private static void requireAdmin() {
        if (!RequestIdentity.isAdmin()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Administrator privileges required");
        }
    }
}
