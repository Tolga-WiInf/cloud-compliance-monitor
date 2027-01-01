package io.compliance.api.messaging;

import io.compliance.api.config.RabbitConfig;
import io.compliance.api.grpc.FindingsClientService;
import io.compliance.api.repository.AuditJobRepository;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class AuditResultListener {

    private static final Logger log = LoggerFactory.getLogger(AuditResultListener.class);

    private final AuditJobRepository auditJobRepository;
    private final FindingsClientService findingsClientService;

    public AuditResultListener(AuditJobRepository auditJobRepository,
                               FindingsClientService findingsClientService) {
        this.auditJobRepository = auditJobRepository;
        this.findingsClientService = findingsClientService;
    }

    @RabbitListener(queues = RabbitConfig.AUDIT_RESULTS_QUEUE)
    @Transactional
    public void onAuditCompleted(AuditCompletedEvent event) {
        log.info("Received AuditCompletedEvent for auditId={} status={} score={}%",
                event.auditId(), event.status(), event.complianceScore());

        auditJobRepository.findById(event.auditId()).ifPresentOrElse(job -> {
            job.setStatus(event.status());
            job.setComplianceScore(event.complianceScore());
            job.setTotalChecks(event.totalChecks());
            job.setPassedChecks(event.passedChecks());
            job.setFailedChecks(event.failedChecks());
            job.setCompletedAt(event.completedAt() != null ? Instant.parse(event.completedAt()) : Instant.now());
            job.setErrorMessage(event.errorMessage());
            auditJobRepository.save(job);
            findingsClientService.warmCache(event.auditId());
        }, () -> log.warn("AuditJob not found in audit_db for completed auditId={}", event.auditId()));
    }
}
