package com.test.backend.alerts.interfaces.rest;

import com.test.backend.alerts.application.internal.eventhandlers.OutboxEventPublishedHandler;
import com.test.backend.shared.application.CurrentWorkspaceService;
import com.test.backend.shared.infrastructure.persistence.jpa.repositories.SharedEventOutboxRepository;
import com.test.backend.shared.interfaces.rest.resources.ApiErrorResource;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/alerts/outbox")
public class OutboxAdminController {

    private final SharedEventOutboxRepository sharedEventOutboxRepository;
    private final OutboxEventPublishedHandler outboxEventPublishedHandler;
    private final CurrentWorkspaceService currentWorkspaceService;

    public OutboxAdminController(SharedEventOutboxRepository sharedEventOutboxRepository,
                                 OutboxEventPublishedHandler outboxEventPublishedHandler,
                                 CurrentWorkspaceService currentWorkspaceService) {
        this.sharedEventOutboxRepository = sharedEventOutboxRepository;
        this.outboxEventPublishedHandler = outboxEventPublishedHandler;
        this.currentWorkspaceService = currentWorkspaceService;
    }

    @GetMapping("/failed")
    public ResponseEntity<?> failed(@RequestParam(value = "limit", defaultValue = "50") int limit,
                                    HttpServletRequest request) {
        if (!currentWorkspaceService.isCurrentUserAdmin()) {
            return ApiErrorResource.response(HttpStatus.FORBIDDEN, "Admin privileges required", request);
        }
        var failedEvents = sharedEventOutboxRepository.findAll().stream()
                .filter(e -> "FAILED".equals(e.getStatus()))
                .limit(limit)
                .map(e -> Map.<String, Object>of(
                        "eventId", e.getEventId(),
                        "eventType", e.getEventType(),
                        "aggregateType", e.getAggregateType(),
                        "aggregateId", e.getAggregateId(),
                        "retryCount", e.getRetryCount(),
                        "lastError", e.getLastError() != null ? e.getLastError() : "",
                        "occurredAt", e.getOccurredAt()
                ))
                .toList();
        return ResponseEntity.ok(failedEvents);
    }

    @GetMapping("/stats")
    public ResponseEntity<?> stats(HttpServletRequest request) {
        if (!currentWorkspaceService.isCurrentUserAdmin()) {
            return ApiErrorResource.response(HttpStatus.FORBIDDEN, "Admin privileges required", request);
        }
        var all = sharedEventOutboxRepository.findAll();
        long pending = all.stream().filter(e -> "PENDING".equals(e.getStatus())).count();
        long published = all.stream().filter(e -> "PUBLISHED".equals(e.getStatus())).count();
        long failed = all.stream().filter(e -> "FAILED".equals(e.getStatus())).count();
        return ResponseEntity.ok(Map.of(
                "pending", pending,
                "published", published,
                "failed", failed,
                "deliveredSinceStartup", outboxEventPublishedHandler.getDeliveredCount()));
    }

    @PostMapping("/failed/{id}/retry")
    public ResponseEntity<Map<String, Object>> retryFailed(@PathVariable Long id) {
        if (!currentWorkspaceService.isCurrentUserAdmin()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        int requeued = sharedEventOutboxRepository.requeueFailedById(id);
        if (requeued == 0) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.accepted().body(Map.of("status", "REQUEUED", "id", id));
    }

    @PostMapping("/failed/retry-all")
    public ResponseEntity<Map<String, Object>> retryAllFailed() {
        if (!currentWorkspaceService.isCurrentUserAdmin()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        int requeued = sharedEventOutboxRepository.requeueAllFailed();
        return ResponseEntity.accepted().body(Map.of("status", "REQUEUED", "requeued", requeued));
    }
}
