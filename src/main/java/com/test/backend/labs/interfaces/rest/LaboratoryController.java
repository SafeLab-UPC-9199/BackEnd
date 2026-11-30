package com.test.backend.labs.interfaces.rest;

import com.test.backend.labs.domain.model.commands.DeleteLaboratoryCommand;
import com.test.backend.labs.domain.model.queries.GetAllLaboratoriesQuery;
import com.test.backend.labs.domain.model.queries.GetLaboratoryByIdQuery;
import com.test.backend.labs.domain.services.LaboratoryCommandService;
import com.test.backend.labs.domain.services.LaboratoryQueryService;
import com.test.backend.labs.interfaces.rest.resources.CreateLaboratoryResource;
import com.test.backend.labs.interfaces.rest.resources.LaboratoryResource;
import com.test.backend.labs.interfaces.rest.resources.UpdateLaboratoryResource;
import com.test.backend.labs.interfaces.rest.transform.CreateLaboratoryCommandFromResourceAssembler;
import com.test.backend.labs.interfaces.rest.transform.LaboratoryResourceFromEntityAssembler;
import com.test.backend.labs.interfaces.rest.transform.UpdateLaboratoryCommandFromResourceAssembler;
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

import java.util.List;

@Tag(name = "Laboratories", description = "Laboratory management API")
@RestController
@RequestMapping("/api/v1/laboratories")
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
public class LaboratoryController {

    private final LaboratoryCommandService laboratoryCommandService;
    private final LaboratoryQueryService laboratoryQueryService;

    public LaboratoryController(LaboratoryCommandService laboratoryCommandService,
                                LaboratoryQueryService laboratoryQueryService) {
        this.laboratoryCommandService = laboratoryCommandService;
        this.laboratoryQueryService = laboratoryQueryService;
    }

    @GetMapping
    @Operation(summary = "Get all laboratories", description = "Retrieves all laboratories registered in the system")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Laboratories retrieved successfully")
    })
    public ResponseEntity<List<LaboratoryResource>> getAllLaboratories() {
        var laboratories = laboratoryQueryService.handle(new GetAllLaboratoriesQuery());
        var resources = laboratories.stream()
                .map(LaboratoryResourceFromEntityAssembler::toResourceFromEntity)
                .toList();
        return ResponseEntity.ok(resources);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get laboratory by ID", description = "Retrieves a laboratory by its unique identifier")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Laboratory retrieved successfully")
    })
    public ResponseEntity<?> getLaboratoryById(@PathVariable Long id, HttpServletRequest request) {
        var result = laboratoryQueryService.handle(new GetLaboratoryByIdQuery(id));
        if (result.isEmpty()) {
            return ApiErrorResource.response(HttpStatus.NOT_FOUND, "Laboratory not found", request);
        }
        return ResponseEntity.ok(LaboratoryResourceFromEntityAssembler.toResourceFromEntity(result.get()));
    }

    @PostMapping
    @Operation(summary = "Create a new laboratory", description = "Creates and registers a new laboratory")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "Laboratory created successfully")
    })
    public ResponseEntity<?> createLaboratory(@RequestBody CreateLaboratoryResource resource,
                                              HttpServletRequest request) {
        if (resource == null || isBlank(resource.name()) || isBlank(resource.labCode())) {
            return ApiErrorResource.response(HttpStatus.BAD_REQUEST, "Laboratory name and labCode are required", request);
        }
        var command = CreateLaboratoryCommandFromResourceAssembler.toCommandFromResource(resource);
        var result = laboratoryCommandService.handle(command);
        if (result.isEmpty()) {
            return ApiErrorResource.response(HttpStatus.BAD_REQUEST, "Invalid laboratory data", request);
        }
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(LaboratoryResourceFromEntityAssembler.toResourceFromEntity(result.get()));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update an existing laboratory", description = "Updates the attributes and configuration of an existing laboratory")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Laboratory updated successfully")
    })
    public ResponseEntity<?> updateLaboratory(@PathVariable Long id,
                                              @RequestBody UpdateLaboratoryResource resource,
                                              HttpServletRequest request) {
        if (resource == null || isBlank(resource.name()) || isBlank(resource.labCode())) {
            return ApiErrorResource.response(HttpStatus.BAD_REQUEST, "Laboratory name and labCode are required", request);
        }
        var command = UpdateLaboratoryCommandFromResourceAssembler.toCommandFromResource(id, resource);
        var result = laboratoryCommandService.handle(command);
        if (result.isEmpty()) {
            return ApiErrorResource.response(HttpStatus.NOT_FOUND, "Laboratory not found", request);
        }
        return ResponseEntity.ok(LaboratoryResourceFromEntityAssembler.toResourceFromEntity(result.get()));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete laboratory by ID", description = "Deletes a laboratory by its unique identifier")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "Laboratory deleted successfully")
    })
    public ResponseEntity<?> deleteLaboratory(@PathVariable Long id, HttpServletRequest request) {
        try {
            laboratoryCommandService.handle(new DeleteLaboratoryCommand(id));
            return ResponseEntity.noContent().build();
        } catch (IllegalArgumentException e) {
            return ApiErrorResource.response(HttpStatus.NOT_FOUND, e.getMessage(), request);
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
