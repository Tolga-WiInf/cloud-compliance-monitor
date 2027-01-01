package io.compliance.api.dto;

public record AuditSummaryResponse(
        String auditId,
        String targetNamespace,
        String status,
        Integer complianceScore,
        Integer totalChecks,
        Integer passedChecks,
        Integer failedChecks,
        String requestedAt,
        String completedAt
) {}
