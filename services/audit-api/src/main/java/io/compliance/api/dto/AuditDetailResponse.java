package io.compliance.api.dto;

import java.util.List;

public record AuditDetailResponse(
        String auditId,
        String targetNamespace,
        String status,
        Integer complianceScore,
        Integer totalChecks,
        Integer passedChecks,
        Integer failedChecks,
        String requestedAt,
        String completedAt,
        boolean degraded,
        String dataSource,
        String circuitBreakerState,
        String degradedReason,
        List<FindingDto> findings
) {}
