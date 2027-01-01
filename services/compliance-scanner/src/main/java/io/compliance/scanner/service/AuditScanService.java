package io.compliance.scanner.service;

import io.compliance.scanner.messaging.AuditCompletedEvent;
import io.compliance.scanner.messaging.AuditRequestedEvent;
import io.compliance.scanner.model.ComplianceFindingEntity;
import io.compliance.scanner.model.ScanReportEntity;
import io.compliance.scanner.repository.ComplianceFindingRepository;
import io.compliance.scanner.repository.ScanReportRepository;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuditScanService {

    private static final Logger log = LoggerFactory.getLogger(AuditScanService.class);

    private final ComplianceRuleEngine ruleEngine;
    private final ScanReportRepository reportRepository;
    private final ComplianceFindingRepository findingRepository;

    public AuditScanService(ComplianceRuleEngine ruleEngine,
                            ScanReportRepository reportRepository,
                            ComplianceFindingRepository findingRepository) {
        this.ruleEngine = ruleEngine;
        this.reportRepository = reportRepository;
        this.findingRepository = findingRepository;
    }

    @Transactional
    public AuditCompletedEvent executeAudit(AuditRequestedEvent event) {
        if (event.auditId() == null || event.auditId().isBlank()
                || event.targetNamespace() == null || event.targetNamespace().isBlank()) {
            throw new IllegalArgumentException("Invalid AuditRequestedEvent: auditId and targetNamespace are required");
        }

        // Gezielter Poison-Pill-Trigger fuer den DLQ-Nachweis im Resilienz-Test
        if ("poison-pill".equalsIgnoreCase(event.targetNamespace().trim())) {
            throw new IllegalStateException("Simulated poison-pill audit message for DLQ verification");
        }

        log.info("Starting compliance scan for auditId={} namespace={}", event.auditId(), event.targetNamespace());

        List<ComplianceFindingEntity> findings = ruleEngine.scanNamespace(event.auditId(), event.targetNamespace());

        int totalChecks = findings.size();
        int passedChecks = (int) findings.stream().filter(f -> "PASS".equals(f.getStatus())).count();
        int failedChecks = totalChecks - passedChecks;
        int score = totalChecks == 0 ? 100 : (int) Math.round((passedChecks * 100.0) / totalChecks);
        Instant now = Instant.now();

        findingRepository.deleteByAuditId(event.auditId());
        findingRepository.saveAll(findings);

        ScanReportEntity report = new ScanReportEntity(
                event.auditId(),
                event.targetNamespace(),
                score,
                totalChecks,
                passedChecks,
                failedChecks,
                now
        );
        reportRepository.save(report);

        log.info("Completed compliance scan for auditId={}: score={}%, passed={}/{}",
                event.auditId(), score, passedChecks, totalChecks);

        return new AuditCompletedEvent(
                event.auditId(),
                event.targetNamespace(),
                "COMPLETED",
                score,
                totalChecks,
                passedChecks,
                failedChecks,
                now.toString(),
                null
        );
    }
}
