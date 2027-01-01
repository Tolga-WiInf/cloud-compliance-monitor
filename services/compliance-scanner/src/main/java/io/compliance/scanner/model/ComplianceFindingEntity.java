package io.compliance.scanner.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

@Entity
@Table(name = "compliance_findings", indexes = {
        @Index(name = "idx_findings_audit_id", columnList = "audit_id")
})
public class ComplianceFindingEntity {

    @Id
    @Column(name = "finding_id", length = 64, nullable = false)
    private String findingId;

    @Column(name = "audit_id", length = 64, nullable = false)
    private String auditId;

    @Column(name = "rule_id", length = 32, nullable = false)
    private String ruleId;

    @Column(name = "workload_name", length = 128, nullable = false)
    private String workloadName;

    @Column(name = "severity", length = 32, nullable = false)
    private String severity;

    @Column(name = "status", length = 32, nullable = false)
    private String status;

    @Column(name = "message", columnDefinition = "TEXT", nullable = false)
    private String message;

    @Column(name = "remediation_hint", columnDefinition = "TEXT", nullable = false)
    private String remediationHint;

    public ComplianceFindingEntity() {}

    public ComplianceFindingEntity(String findingId, String auditId, String ruleId, String workloadName,
                                   String severity, String status, String message, String remediationHint) {
        this.findingId = findingId;
        this.auditId = auditId;
        this.ruleId = ruleId;
        this.workloadName = workloadName;
        this.severity = severity;
        this.status = status;
        this.message = message;
        this.remediationHint = remediationHint;
    }

    public String getFindingId() { return findingId; }
    public void setFindingId(String findingId) { this.findingId = findingId; }
    public String getAuditId() { return auditId; }
    public void setAuditId(String auditId) { this.auditId = auditId; }
    public String getRuleId() { return ruleId; }
    public void setRuleId(String ruleId) { this.ruleId = ruleId; }
    public String getWorkloadName() { return workloadName; }
    public void setWorkloadName(String workloadName) { this.workloadName = workloadName; }
    public String getSeverity() { return severity; }
    public void setSeverity(String severity) { this.severity = severity; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public String getRemediationHint() { return remediationHint; }
    public void setRemediationHint(String remediationHint) { this.remediationHint = remediationHint; }
}
