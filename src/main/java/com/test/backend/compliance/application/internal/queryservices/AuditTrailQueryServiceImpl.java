package com.test.backend.compliance.application.internal.queryservices;

import com.test.backend.compliance.domain.model.aggregates.AuditTrail;
import com.test.backend.compliance.domain.model.queries.GetAuditTrailsQuery;
import com.test.backend.compliance.domain.services.AuditTrailQueryService;
import com.test.backend.compliance.infrastructure.persistence.jpa.repositories.AuditTrailRepository;
import com.test.backend.shared.application.CurrentWorkspaceService;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

@Service
@Transactional(readOnly = true)
public class AuditTrailQueryServiceImpl implements AuditTrailQueryService {

    private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "createdAt");

    private final AuditTrailRepository auditTrailRepository;
    private final CurrentWorkspaceService currentWorkspaceService;

    public AuditTrailQueryServiceImpl(
            AuditTrailRepository auditTrailRepository,
            CurrentWorkspaceService currentWorkspaceService
    ) {
        this.auditTrailRepository = auditTrailRepository;
        this.currentWorkspaceService = currentWorkspaceService;
    }

    @Override
    public List<AuditTrail> handle(GetAuditTrailsQuery query) {
        boolean isAdmin = currentWorkspaceService.isCurrentUserAdmin();
        var workspaceIdOpt = currentWorkspaceService.getCurrentWorkspaceId();
        if (!isAdmin && workspaceIdOpt.isEmpty()) {
            throw new AccessDeniedException("Workspace context required");
        }
        if (!isAdmin && query.organizationId() != null && !query.organizationId().equals(workspaceIdOpt.get())) {
            throw new AccessDeniedException("Cross-organization audit access denied");
        }

        List<AuditTrail> trails = loadTrails(query, isAdmin);
        if (isAdmin) {
            return trails;
        }

        Long workspaceId = workspaceIdOpt.get();
        return trails.stream()
                .filter(t -> t.getOrganizationId() != null && t.getOrganizationId().equals(workspaceId))
                .toList();
    }

    private List<AuditTrail> loadTrails(GetAuditTrailsQuery query, boolean isAdmin) {
        boolean hasTarget = hasText(query.targetId());
        boolean hasAction = hasText(query.action());
        boolean hasExtendedFilters = hasText(query.user())
                || (isAdmin && query.organizationId() != null)
                || query.from() != null
                || query.to() != null;

        if (hasExtendedFilters) {
            return auditTrailRepository.findAll(byFilters(query, isAdmin), NEWEST_FIRST);
        }
        if (hasTarget && hasAction) {
            return auditTrailRepository.findByTargetIdAndAction(query.targetId(), query.action());
        }
        if (hasTarget) {
            return auditTrailRepository.findByTargetId(query.targetId());
        }
        if (hasAction) {
            return auditTrailRepository.findByAction(query.action());
        }
        return auditTrailRepository.findAll(NEWEST_FIRST);
    }

    private static Specification<AuditTrail> byFilters(GetAuditTrailsQuery query, boolean includeOrgFilter) {
        return (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (hasText(query.targetId())) {
                predicates.add(cb.equal(root.get("targetId"), query.targetId()));
            }
            if (hasText(query.action())) {
                predicates.add(cb.equal(root.get("action"), query.action()));
            }
            if (hasText(query.user())) {
                predicates.add(cb.equal(root.get("actor"), query.user()));
            }
            if (includeOrgFilter && query.organizationId() != null) {
                predicates.add(cb.equal(root.get("organizationId"), query.organizationId()));
            }
            if (query.from() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), Date.from(query.from())));
            }
            if (query.to() != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("createdAt"), Date.from(query.to())));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
