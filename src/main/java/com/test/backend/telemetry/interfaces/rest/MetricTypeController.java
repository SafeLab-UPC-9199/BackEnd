package com.test.backend.telemetry.interfaces.rest;

import com.test.backend.shared.application.CurrentWorkspaceService;
import com.test.backend.shared.interfaces.rest.resources.ApiErrorResource;
import com.test.backend.telemetry.domain.model.commands.DeleteMetricTypeCommand;
import com.test.backend.telemetry.domain.model.queries.GetActiveMetricTypesQuery;
import com.test.backend.telemetry.domain.model.queries.GetAllMetricTypesQuery;
import com.test.backend.telemetry.domain.services.MetricTypeCommandService;
import com.test.backend.telemetry.domain.services.MetricTypeQueryService;
import com.test.backend.telemetry.interfaces.rest.resources.CreateMetricTypeResource;
import com.test.backend.telemetry.interfaces.rest.resources.MetricTypeResource;
import com.test.backend.telemetry.interfaces.rest.resources.UpdateMetricTypeResource;
import com.test.backend.telemetry.interfaces.rest.transform.CreateMetricTypeCommandFromResourceAssembler;
import com.test.backend.telemetry.interfaces.rest.transform.MetricTypeResourceFromEntityAssembler;
import com.test.backend.telemetry.interfaces.rest.transform.UpdateMetricTypeCommandFromResourceAssembler;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "Metric Types", description = "Metric Type catalog management API")
@RestController
@RequestMapping("/api/v1/metric-types")
public class MetricTypeController {

    private final MetricTypeCommandService metricTypeCommandService;
    private final MetricTypeQueryService metricTypeQueryService;
    private final CurrentWorkspaceService currentWorkspaceService;

    public MetricTypeController(MetricTypeCommandService metricTypeCommandService,
                                MetricTypeQueryService metricTypeQueryService,
                                CurrentWorkspaceService currentWorkspaceService) {
        this.metricTypeCommandService = metricTypeCommandService;
        this.metricTypeQueryService = metricTypeQueryService;
        this.currentWorkspaceService = currentWorkspaceService;
    }

    @GetMapping
    @Cacheable("metricTypes")
    @Operation(summary = "Get all metric types")
    public ResponseEntity<List<MetricTypeResource>> getAllMetricTypes() {
        var metricTypes = metricTypeQueryService.handle(new GetAllMetricTypesQuery());
        var resources = metricTypes.stream()
                .map(MetricTypeResourceFromEntityAssembler::toResourceFromEntity)
                .toList();
        return ResponseEntity.ok(resources);
    }

    @GetMapping("/active")
    @Cacheable("activeMetricTypes")
    @Operation(summary = "Get active metric types only")
    public ResponseEntity<List<MetricTypeResource>> getActiveMetricTypes() {
        var metricTypes = metricTypeQueryService.handle(new GetActiveMetricTypesQuery());
        var resources = metricTypes.stream()
                .map(MetricTypeResourceFromEntityAssembler::toResourceFromEntity)
                .toList();
        return ResponseEntity.ok(resources);
    }

    @PostMapping
    @CacheEvict(cacheNames = {"metricTypes", "activeMetricTypes"}, allEntries = true)
    @Operation(summary = "Create a new metric type")
    public ResponseEntity<?> createMetricType(@RequestBody CreateMetricTypeResource resource,
                                              HttpServletRequest request) {
        if (!currentWorkspaceService.isCurrentUserAdmin()) {
            return ApiErrorResource.response(HttpStatus.FORBIDDEN, "Admin privileges required", request);
        }
        if (resource == null || isBlank(resource.key()) || isBlank(resource.displayName()) || isBlank(resource.unit())) {
            return ApiErrorResource.response(HttpStatus.BAD_REQUEST, "Metric key, displayName, and unit are required", request);
        }
        var command = CreateMetricTypeCommandFromResourceAssembler.toCommandFromResource(resource);
        var result = metricTypeCommandService.handle(command);
        if (result.isEmpty()) {
            return ApiErrorResource.response(HttpStatus.BAD_REQUEST, "Invalid metric type data", request);
        }
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(MetricTypeResourceFromEntityAssembler.toResourceFromEntity(result.get()));
    }

    @PutMapping("/{id}")
    @CacheEvict(cacheNames = {"metricTypes", "activeMetricTypes"}, allEntries = true)
    @Operation(summary = "Update an existing metric type")
    public ResponseEntity<?> updateMetricType(@PathVariable Long id,
                                              @RequestBody UpdateMetricTypeResource resource,
                                              HttpServletRequest request) {
        if (!currentWorkspaceService.isCurrentUserAdmin()) {
            return ApiErrorResource.response(HttpStatus.FORBIDDEN, "Admin privileges required", request);
        }
        var command = UpdateMetricTypeCommandFromResourceAssembler.toCommandFromResource(id, resource);
        var result = metricTypeCommandService.handle(command);
        if (result.isEmpty()) {
            return ApiErrorResource.response(HttpStatus.NOT_FOUND, "Metric type not found", request);
        }
        return ResponseEntity.ok(MetricTypeResourceFromEntityAssembler.toResourceFromEntity(result.get()));
    }

    @DeleteMapping("/{id}")
    @CacheEvict(cacheNames = {"metricTypes", "activeMetricTypes"}, allEntries = true)
    @Operation(summary = "Deactivate a metric type (soft delete)")
    public ResponseEntity<?> deleteMetricType(@PathVariable Long id, HttpServletRequest request) {
        if (!currentWorkspaceService.isCurrentUserAdmin()) {
            return ApiErrorResource.response(HttpStatus.FORBIDDEN, "Admin privileges required", request);
        }
        try {
            metricTypeCommandService.handle(new DeleteMetricTypeCommand(id));
            return ResponseEntity.noContent().build();
        } catch (IllegalArgumentException e) {
            return ApiErrorResource.response(HttpStatus.NOT_FOUND, e.getMessage(), request);
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
