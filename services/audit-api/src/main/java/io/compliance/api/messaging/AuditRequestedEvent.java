package io.compliance.api.messaging;

public record AuditRequestedEvent(
        String auditId,
        String targetNamespace,
        String requestedAt
) {}
