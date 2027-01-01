package io.compliance.scanner.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "scan_reports")
public class ScanReportEntity {

    @Id
    @Column(name = "audit_id", length = 64, nullable = false)
    private String auditId;

    @Column(name = "target_namespace", length = 128, nullable = false)
    private String targetNamespace;

    @Column(name = "compliance_score", nullable = false)
    private int complianceScore;

    @Column(name = "total_checks", nullable = false)
    private int totalChecks;

    @Column(name = "passed_checks", nullable = false)
    private int passedChecks;

    @Column(name = "failed_checks", nullable = false)
    private int failedChecks;

    @Column(name = "scanned_at", nullable = false)
    private Instant scannedAt;

    public ScanReportEntity() {}

    public ScanReportEntity(String auditId, String targetNamespace, int complianceScore,
                            int totalChecks, int passedChecks, int failedChecks, Instant scannedAt) {
        this.auditId = auditId;
        this.targetNamespace = targetNamespace;
        this.complianceScore = complianceScore;
        this.totalChecks = totalChecks;
        this.passedChecks = passedChecks;
        this.failedChecks = failedChecks;
        this.scannedAt = scannedAt;
    }

    public String getAuditId() { return auditId; }
    public void setAuditId(String auditId) { this.auditId = auditId; }
    public String getTargetNamespace() { return targetNamespace; }
    public void setTargetNamespace(String targetNamespace) { this.targetNamespace = targetNamespace; }
    public int getComplianceScore() { return complianceScore; }
    public void setComplianceScore(int complianceScore) { this.complianceScore = complianceScore; }
    public int getTotalChecks() { return totalChecks; }
    public void setTotalChecks(int totalChecks) { this.totalChecks = totalChecks; }
    public int getPassedChecks() { return passedChecks; }
    public void setPassedChecks(int passedChecks) { this.passedChecks = passedChecks; }
    public int getFailedChecks() { return failedChecks; }
    public void setFailedChecks(int failedChecks) { this.failedChecks = failedChecks; }
    public Instant getScannedAt() { return scannedAt; }
    public void setScannedAt(Instant scannedAt) { this.scannedAt = scannedAt; }
}
