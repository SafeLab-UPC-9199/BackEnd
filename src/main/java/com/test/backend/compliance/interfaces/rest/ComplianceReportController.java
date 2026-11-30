package com.test.backend.compliance.interfaces.rest;

import com.test.backend.compliance.domain.model.queries.GetComplianceReportsByLaboratoryIdQuery;
import com.test.backend.compliance.domain.services.ComplianceReportQueryService;
import com.test.backend.compliance.interfaces.rest.resources.ComplianceReportResource;
import com.test.backend.compliance.interfaces.rest.transform.ComplianceReportResourceFromEntityAssembler;
import com.test.backend.shared.interfaces.rest.resources.ApiErrorResource;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "Compliance Reports", description = "Compliance report management API")
@RestController
@RequestMapping("/api/v1/laboratories/{laboratoryId}/compliance-reports")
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
public class ComplianceReportController {

    private final ComplianceReportQueryService complianceReportQueryService;

    public ComplianceReportController(ComplianceReportQueryService complianceReportQueryService) {
        this.complianceReportQueryService = complianceReportQueryService;
    }

    @GetMapping
    @Operation(summary = "Get compliance reports by laboratory ID")
    public ResponseEntity<List<ComplianceReportResource>> getComplianceReportsByLaboratoryId(@PathVariable Long laboratoryId) {
        var query = new GetComplianceReportsByLaboratoryIdQuery(laboratoryId);
        var reports = complianceReportQueryService.handle(query);
        var resources = reports.stream()
                .map(ComplianceReportResourceFromEntityAssembler::toResourceFromEntity)
                .toList();
        return ResponseEntity.ok(resources);
    }
}
