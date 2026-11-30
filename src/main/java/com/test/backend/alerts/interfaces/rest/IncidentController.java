package com.test.backend.alerts.interfaces.rest;

import com.test.backend.alerts.domain.model.commands.AcknowledgeIncidentCommand;
import com.test.backend.alerts.domain.model.commands.ApplyEscalationCommand;
import com.test.backend.alerts.domain.model.commands.AttendIncidentCommand;
import com.test.backend.alerts.domain.model.commands.CloseIncidentCommand;
import com.test.backend.alerts.domain.model.commands.ResolveIncidentCommand;
import com.test.backend.alerts.domain.model.queries.GetIncidentByIdQuery;
import com.test.backend.alerts.domain.model.queries.GetIncidentsQuery;
import com.test.backend.alerts.domain.services.IncidentCommandService;
import com.test.backend.alerts.domain.services.IncidentQueryService;
import com.test.backend.alerts.interfaces.rest.resources.CreateIncidentResource;
import com.test.backend.alerts.interfaces.rest.resources.EscalateIncidentResource;
import com.test.backend.alerts.interfaces.rest.resources.IncidentResource;
import com.test.backend.alerts.interfaces.rest.resources.ResolveIncidentResource;
import com.test.backend.alerts.interfaces.rest.transform.CreateIncidentCommandFromResourceAssembler;
import com.test.backend.alerts.interfaces.rest.transform.IncidentResourceFromEntityAssembler;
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

@Tag(name = "Incidents", description = "Incident Management and Response API")
@RestController
@RequestMapping("/api/v1/incidents")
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
public class IncidentController {

    private final IncidentCommandService incidentCommandService;
    private final IncidentQueryService incidentQueryService;

    public IncidentController(IncidentCommandService incidentCommandService, IncidentQueryService incidentQueryService) {
        this.incidentCommandService = incidentCommandService;
        this.incidentQueryService = incidentQueryService;
    }

    @GetMapping
    @Operation(summary = "Get all incidents", description = "Retrieves incidents scoped to user's workspace, optionally filtered by laboratory and status")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Incidents retrieved successfully")
    })
    public ResponseEntity<List<IncidentResource>> getIncidents(
            @RequestParam(required = false) Long laboratoryId,
            @RequestParam(required = false) String status
    ) {
        var incidents = incidentQueryService.handle(new GetIncidentsQuery(laboratoryId, status));
        var resources = incidents.stream()
                .map(IncidentResourceFromEntityAssembler::toResourceFromEntity)
                .toList();
        return ResponseEntity.ok(resources);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get incident by ID", description = "Retrieves a specific incident by its ID")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Incident retrieved successfully")
    })
    public ResponseEntity<?> getIncidentById(@PathVariable Long id, HttpServletRequest request) {
        var result = incidentQueryService.handle(new GetIncidentByIdQuery(id));
        if (result.isEmpty()) {
            return ApiErrorResource.response(HttpStatus.NOT_FOUND, "Incident not found", request);
        }
        return ResponseEntity.ok(IncidentResourceFromEntityAssembler.toResourceFromEntity(result.get()));
    }

    @PostMapping
    @Operation(summary = "Create incident", description = "Creates a new critical incident for a laboratory if no active incident is currently open")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "Incident created successfully")
    })
    public ResponseEntity<?> createIncident(@RequestBody CreateIncidentResource resource, HttpServletRequest request) {
        if (resource == null || resource.laboratoryId() == null || resource.title() == null || resource.title().isBlank()) {
            return ApiErrorResource.response(HttpStatus.BAD_REQUEST, "Incident laboratoryId and title are required", request);
        }
        var command = CreateIncidentCommandFromResourceAssembler.toCommandFromResource(resource);
        var result = incidentCommandService.handle(command);
        if (result.isEmpty()) {
            return ApiErrorResource.response(HttpStatus.BAD_REQUEST, "Invalid incident data", request);
        }
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(IncidentResourceFromEntityAssembler.toResourceFromEntity(result.get()));
    }

    @PostMapping("/{id}/acknowledge")
    @Operation(summary = "Acknowledge incident", description = "Acknowledges receipt and response responsibility for an open incident")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Incident acknowledged successfully")
    })
    public ResponseEntity<?> acknowledgeIncident(@PathVariable Long id, HttpServletRequest request) {
        var result = incidentCommandService.handle(new AcknowledgeIncidentCommand(id));
        if (result.isEmpty()) {
            return ApiErrorResource.response(HttpStatus.NOT_FOUND, "Incident not found", request);
        }
        return ResponseEntity.ok(IncidentResourceFromEntityAssembler.toResourceFromEntity(result.get()));
    }

    @PostMapping("/{id}/attend")
    @Operation(summary = "Attend incident", description = "Transitions incident state to IN_PROGRESS indicating technical response is underway")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Incident transitioned to IN_PROGRESS successfully")
    })
    public ResponseEntity<?> attendIncident(@PathVariable Long id, HttpServletRequest request) {
        try {
            var result = incidentCommandService.handle(new AttendIncidentCommand(id));
            if (result.isEmpty()) {
                return ApiErrorResource.response(HttpStatus.NOT_FOUND, "Incident not found", request);
            }
            return ResponseEntity.ok(IncidentResourceFromEntityAssembler.toResourceFromEntity(result.get()));
        } catch (IllegalStateException e) {
            return ApiErrorResource.response(HttpStatus.BAD_REQUEST, e.getMessage(), request);
        }
    }

    @PostMapping("/{id}/close")
    @Operation(summary = "Close incident", description = "Formally closes an incident that has already been resolved")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Incident closed successfully")
    })
    public ResponseEntity<?> closeIncident(@PathVariable Long id, HttpServletRequest request) {
        try {
            var result = incidentCommandService.handle(new CloseIncidentCommand(id));
            if (result.isEmpty()) {
                return ApiErrorResource.response(HttpStatus.NOT_FOUND, "Incident not found", request);
            }
            return ResponseEntity.ok(IncidentResourceFromEntityAssembler.toResourceFromEntity(result.get()));
        } catch (IllegalStateException e) {
            return ApiErrorResource.response(HttpStatus.BAD_REQUEST, e.getMessage(), request);
        }
    }

    @PostMapping("/{id}/resolve")
    @Operation(summary = "Resolve incident", description = "Resolves an incident by attaching regulatory corrective action notes")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Incident resolved successfully")
    })
    public ResponseEntity<?> resolveIncident(@PathVariable Long id,
                                            @RequestBody ResolveIncidentResource resource,
                                            HttpServletRequest request) {
        if (resource == null) {
            return ApiErrorResource.response(HttpStatus.BAD_REQUEST, "Corrective action payload is required", request);
        }
        try {
            var result = incidentCommandService.handle(new ResolveIncidentCommand(id, resource.actionTaken(), resource.technicianId()));
            if (result.isEmpty()) {
                return ApiErrorResource.response(HttpStatus.NOT_FOUND, "Incident not found", request);
            }
            return ResponseEntity.ok(IncidentResourceFromEntityAssembler.toResourceFromEntity(result.get()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ApiErrorResource.response(HttpStatus.BAD_REQUEST, e.getMessage(), request);
        }
    }

    @PostMapping("/{id}/escalate")
    @Operation(summary = "Escalate incident", description = "Escalates an unaddressed incident to the next supervisory tier")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Incident escalated successfully")
    })
    public ResponseEntity<?> escalateIncident(@PathVariable Long id,
                                              @RequestBody(required = false) EscalateIncidentResource resource,
                                              HttpServletRequest request) {
        String nextRole = (resource != null && resource.nextRole() != null) ? resource.nextRole() : "SAFETY_MANAGER";
        var result = incidentCommandService.handle(new ApplyEscalationCommand(id, nextRole));
        if (result.isEmpty()) {
            return ApiErrorResource.response(HttpStatus.NOT_FOUND, "Incident not found", request);
        }
        return ResponseEntity.ok(IncidentResourceFromEntityAssembler.toResourceFromEntity(result.get()));
    }
}
