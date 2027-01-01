package io.compliance.api.dto;

public record CreateAuditResponse(
        String auditId,
        String targetNamespace,
        String status,
        boolean idempotentReplay,
        String requestedAt
) {}
