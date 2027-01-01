package io.compliance.api.messaging;

public record AuditCompletedEvent(
        String auditId,
        String targetNamespace,
        String status,
        int complianceScore,
        int totalChecks,
        int passedChecks,
        int failedChecks,
        String completedAt,
        String errorMessage
) {}
