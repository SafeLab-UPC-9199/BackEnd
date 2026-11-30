package com.test.backend.iam.application.internal.security;

import com.test.backend.compliance.domain.model.aggregates.AuditTrail;
import com.test.backend.compliance.infrastructure.persistence.jpa.repositories.AuditTrailRepository;
import org.springframework.stereotype.Service;

@Service
public class SecurityAuditService {

    private final AuditTrailRepository auditTrailRepository;

    public SecurityAuditService(AuditTrailRepository auditTrailRepository) {
        this.auditTrailRepository = auditTrailRepository;
    }

    public void record(String action, String actor, Long organizationId, String ipAddress, String details) {
        String safeActor = (actor != null && !actor.isBlank()) ? actor : "unknown";
        auditTrailRepository.save(new AuditTrail(
                safeActor,
                "SECURITY",
                action,
                safeActor,
                organizationId,
                ipAddress,
                details
        ));
    }
}
