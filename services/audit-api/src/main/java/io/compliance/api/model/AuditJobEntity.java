package io.compliance.api.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "audit_jobs")
public class AuditJobEntity {

    @Id
    @Column(name = "audit_id", length = 64, nullable = false)
    private String auditId;

    @Column(name = "target_namespace", length = 128, nullable = false)
    private String targetNamespace;

    @Column(name = "status", length = 32, nullable = false)
    private String status;

    @Column(name = "compliance_score")
    private Integer complianceScore;

    @Column(name = "total_checks")
    private Integer totalChecks;

    @Column(name = "passed_checks")
    private Integer passedChecks;

    @Column(name = "failed_checks")
    private Integer failedChecks;

    @Column(name = "requested_at", nullable = false)
    private Instant requestedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    public AuditJobEntity() {}

    public AuditJobEntity(String auditId, String targetNamespace, String status, Instant requestedAt) {
        this.auditId = auditId;
        this.targetNamespace = targetNamespace;
        this.status = status;
        this.requestedAt = requestedAt;
    }

    public String getAuditId() { return auditId; }
    public void setAuditId(String auditId) { this.auditId = auditId; }
    public String getTargetNamespace() { return targetNamespace; }
    public void setTargetNamespace(String targetNamespace) { this.targetNamespace = targetNamespace; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Integer getComplianceScore() { return complianceScore; }
    public void setComplianceScore(Integer complianceScore) { this.complianceScore = complianceScore; }
    public Integer getTotalChecks() { return totalChecks; }
    public void setTotalChecks(Integer totalChecks) { this.totalChecks = totalChecks; }
    public Integer getPassedChecks() { return passedChecks; }
    public void setPassedChecks(Integer passedChecks) { this.passedChecks = passedChecks; }
    public Integer getFailedChecks() { return failedChecks; }
    public void setFailedChecks(Integer failedChecks) { this.failedChecks = failedChecks; }
    public Instant getRequestedAt() { return requestedAt; }
    public void setRequestedAt(Instant requestedAt) { this.requestedAt = requestedAt; }
    public Instant getCompletedAt() { return completedAt; }
    public void setCompletedAt(Instant completedAt) { this.completedAt = completedAt; }
    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
}
