package io.compliance.scanner.messaging;

public record AuditRequestedEvent(
        String auditId,
        String targetNamespace,
        String requestedAt
) {}
