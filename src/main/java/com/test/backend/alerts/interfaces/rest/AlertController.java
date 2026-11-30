package com.test.backend.alerts.interfaces.rest;

import com.test.backend.alerts.domain.model.aggregates.Alert;
import com.test.backend.alerts.domain.model.commands.AcknowledgeAlertCommand;
import com.test.backend.alerts.domain.model.commands.AttendAlertCommand;
import com.test.backend.alerts.domain.model.commands.CloseAlertCommand;
import com.test.backend.alerts.domain.model.commands.DeleteAlertCommand;
import com.test.backend.alerts.domain.model.commands.ResolveAlertCommand;
import com.test.backend.alerts.domain.model.queries.GetAlertByIdQuery;
import com.test.backend.alerts.domain.model.queries.GetAllAlertsQuery;
import com.test.backend.alerts.domain.services.AlertCommandService;
import com.test.backend.alerts.domain.services.AlertQueryService;
import com.test.backend.alerts.interfaces.rest.resources.AlertResource;
import com.test.backend.alerts.interfaces.rest.resources.CreateAlertResource;
import com.test.backend.alerts.interfaces.rest.resources.UpdateAlertResource;
import com.test.backend.alerts.interfaces.rest.transform.AlertResourceFromEntityAssembler;
import com.test.backend.alerts.interfaces.rest.transform.CreateAlertCommandFromResourceAssembler;
import com.test.backend.alerts.interfaces.rest.transform.UpdateAlertCommandFromResourceAssembler;
import com.test.backend.automation.domain.model.aggregates.EquipmentThreshold;
import com.test.backend.automation.domain.model.aggregates.SensorConfiguration;
import com.test.backend.automation.infrastructure.persistence.jpa.repositories.EquipmentThresholdRepository;
import com.test.backend.automation.infrastructure.persistence.jpa.repositories.SensorConfigurationRepository;
import com.test.backend.shared.interfaces.rest.resources.ApiErrorResource;
import com.test.backend.telemetry.domain.model.aggregates.SensorReading;
import com.test.backend.telemetry.infrastructure.persistence.jpa.repositories.SensorReadingRepository;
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

import java.util.Comparator;
import java.util.List;

@Tag(name = "Alerts", description = "Alert management API")
@RestController
@RequestMapping("/api/v1/alerts")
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
public class AlertController {

    private final AlertCommandService alertCommandService;
    private final AlertQueryService alertQueryService;
    private final SensorConfigurationRepository sensorConfigurationRepository;
    private final SensorReadingRepository sensorReadingRepository;
    private final EquipmentThresholdRepository equipmentThresholdRepository;

    public AlertController(AlertCommandService alertCommandService,
                           AlertQueryService alertQueryService,
                           SensorConfigurationRepository sensorConfigurationRepository,
                           SensorReadingRepository sensorReadingRepository,
                           EquipmentThresholdRepository equipmentThresholdRepository) {
        this.alertCommandService = alertCommandService;
        this.alertQueryService = alertQueryService;
        this.sensorConfigurationRepository = sensorConfigurationRepository;
        this.sensorReadingRepository = sensorReadingRepository;
        this.equipmentThresholdRepository = equipmentThresholdRepository;
    }

    @GetMapping
    @Operation(summary = "Get all alerts", description = "Retrieves all alerts registered in the system")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Alerts retrieved successfully")
    })
    public ResponseEntity<List<AlertResource>> getAllAlerts() {
        var alerts = alertQueryService.handle(new GetAllAlertsQuery());
        var resources = alerts.stream()
                .map(this::toEnrichedResource)
                .toList();
        return ResponseEntity.ok(resources);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get alert by ID", description = "Retrieves an alert by its unique identifier")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Alert retrieved successfully")
    })
    public ResponseEntity<?> getAlertById(@PathVariable Long id, HttpServletRequest request) {
        var result = alertQueryService.handle(new GetAlertByIdQuery(id));
        if (result.isEmpty()) {
            return ApiErrorResource.response(HttpStatus.NOT_FOUND, "Alert not found", request);
        }
        return ResponseEntity.ok(toEnrichedResource(result.get()));
    }

    @PostMapping
    @Operation(summary = "Create a new alert", description = "Creates and registers a new alert event")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "Alert created successfully")
    })
    public ResponseEntity<?> createAlert(@RequestBody CreateAlertResource resource, HttpServletRequest request) {
        if (resource == null || isBlank(resource.title()) || isBlank(resource.severity())) {
            return ApiErrorResource.response(HttpStatus.BAD_REQUEST, "Alert title and severity are required", request);
        }
        var command = CreateAlertCommandFromResourceAssembler.toCommandFromResource(resource);
        var result = alertCommandService.handle(command);
        if (result.isEmpty()) {
            return ApiErrorResource.response(HttpStatus.BAD_REQUEST, "Invalid alert data", request);
        }
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(toEnrichedResource(result.get()));
    }

    @PostMapping("/{id}/acknowledge")
    @Operation(summary = "Acknowledge alert", description = "Acknowledges alert responsibility")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Alert acknowledged successfully")
    })
    public ResponseEntity<?> acknowledgeAlert(@PathVariable Long id, HttpServletRequest request) {
        return transitionAlert(alertCommandService.handle(new AcknowledgeAlertCommand(id)), request);
    }

    @PostMapping("/{id}/attend")
    @Operation(summary = "Attend alert", description = "Transitions alert status to IN_PROGRESS")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Alert transitioned to IN_PROGRESS successfully")
    })
    public ResponseEntity<?> attendAlert(@PathVariable Long id, HttpServletRequest request) {
        return transitionAlert(alertCommandService.handle(new AttendAlertCommand(id)), request);
    }

    @PostMapping("/{id}/resolve")
    @Operation(summary = "Resolve alert", description = "Resolves an active alert")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Alert resolved successfully")
    })
    public ResponseEntity<?> resolveAlert(@PathVariable Long id, HttpServletRequest request) {
        return transitionAlert(alertCommandService.handle(new ResolveAlertCommand(id)), request);
    }

    @PostMapping("/{id}/close")
    @Operation(summary = "Close alert", description = "Formally closes a resolved alert")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Alert closed successfully")
    })
    public ResponseEntity<?> closeAlert(@PathVariable Long id, HttpServletRequest request) {
        return transitionAlert(alertCommandService.handle(new CloseAlertCommand(id)), request);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update an existing alert", description = "Updates the attributes of an existing alert")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Alert updated successfully")
    })
    public ResponseEntity<?> updateAlert(@PathVariable Long id,
                                         @RequestBody UpdateAlertResource resource,
                                         HttpServletRequest request) {
        var command = UpdateAlertCommandFromResourceAssembler.toCommandFromResource(id, resource);
        var result = alertCommandService.handle(command);
        if (result.isEmpty()) {
            return ApiErrorResource.response(HttpStatus.NOT_FOUND, "Alert not found", request);
        }
        return ResponseEntity.ok(toEnrichedResource(result.get()));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete alert by ID", description = "Deletes an alert by its unique identifier")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "Alert deleted successfully")
    })
    public ResponseEntity<?> deleteAlert(@PathVariable Long id, HttpServletRequest request) {
        try {
            alertCommandService.handle(new DeleteAlertCommand(id));
            return ResponseEntity.noContent().build();
        } catch (IllegalArgumentException e) {
            return ApiErrorResource.response(HttpStatus.NOT_FOUND, e.getMessage(), request);
        }
    }

    private ResponseEntity<?> transitionAlert(java.util.Optional<Alert> result,
                                              HttpServletRequest request) {
        if (result.isEmpty()) {
            return ApiErrorResource.response(HttpStatus.NOT_FOUND, "Alert not found", request);
        }
        return ResponseEntity.ok(toEnrichedResource(result.get()));
    }

    private AlertResource toEnrichedResource(Alert alert) {
        if (alert == null || alert.getLaboratory() == null) {
            return AlertResourceFromEntityAssembler.toResourceFromEntity(alert);
        }
        Long labId = alert.getLaboratory().getId();
        Long workspaceId = alert.getLaboratory().getWorkspace() != null
                ? alert.getLaboratory().getWorkspace().getId()
                : null;
        SensorConfiguration fallbackSensor = alert.getSensorConfiguration();
        if (fallbackSensor == null && workspaceId != null) {
            fallbackSensor = sensorConfigurationRepository.findByLaboratoryWorkspaceId(workspaceId).stream()
                    .filter(s -> s.getLaboratory() != null && labId.equals(s.getLaboratory().getId()))
                    .findFirst()
                    .orElse(null);
        }
        EquipmentThreshold fallbackEquipment = (fallbackSensor != null && fallbackSensor.getEquipment() != null)
                ? fallbackSensor.getEquipment()
                : equipmentThresholdRepository.findByLaboratoryId(labId).stream().findFirst().orElse(null);
        final Long targetSensorId = fallbackSensor != null ? fallbackSensor.getId() : null;
        SensorReading latestReading = sensorReadingRepository.findByLaboratoryId(labId).stream()
                .filter(r -> targetSensorId == null
                        || (r.getSensorConfiguration() != null && targetSensorId.equals(r.getSensorConfiguration().getId())))
                .max(Comparator.comparing(SensorReading::getRecordedAt, Comparator.nullsFirst(Comparator.naturalOrder()))
                        .thenComparing(SensorReading::getId, Comparator.nullsFirst(Comparator.naturalOrder())))
                .orElse(null);
        return AlertResourceFromEntityAssembler.toResourceFromEntity(alert, fallbackSensor, latestReading, fallbackEquipment);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
