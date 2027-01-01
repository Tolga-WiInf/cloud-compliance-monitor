package io.compliance.api.api;

public class AuditNotFoundException extends RuntimeException {
    private final String auditId;

    public AuditNotFoundException(String auditId) {
        super("Audit with id '" + auditId + "' was not found.");
        this.auditId = auditId;
    }

    public String getAuditId() {
        return auditId;
    }
}
