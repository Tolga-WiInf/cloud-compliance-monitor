package io.compliance.api.service;

import io.compliance.api.api.AuditNotFoundException;
import io.compliance.api.config.RabbitConfig;
import io.compliance.api.dto.AuditDetailResponse;
import io.compliance.api.dto.AuditSummaryResponse;
import io.compliance.api.dto.CachedFindingsSnapshot;
import io.compliance.api.dto.CreateAuditRequest;
import io.compliance.api.dto.CreateAuditResponse;
import io.compliance.api.grpc.FindingsClientService;
import io.compliance.api.messaging.AuditRequestedEvent;
import io.compliance.api.model.AuditJobEntity;
import io.compliance.api.repository.AuditJobRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

@Service
public class AuditOrchestrationService {

    private static final Logger log = LoggerFactory.getLogger(AuditOrchestrationService.class);
    private static final String IDEMPOTENCY_PREFIX = "idempotency:audit:";
    private static final Duration IDEMPOTENCY_TTL = Duration.ofHours(24);

    private final AuditJobRepository auditJobRepository;
    private final StringRedisTemplate redisTemplate;
    private final RabbitTemplate rabbitTemplate;
    private final FindingsClientService findingsClientService;

    public AuditOrchestrationService(
            AuditJobRepository auditJobRepository,
            StringRedisTemplate redisTemplate,
            RabbitTemplate rabbitTemplate,
            FindingsClientService findingsClientService) {
        this.auditJobRepository = auditJobRepository;
        this.redisTemplate = redisTemplate;
        this.rabbitTemplate = rabbitTemplate;
        this.findingsClientService = findingsClientService;
    }

    public CreateAuditResponse createAudit(CreateAuditRequest request, String idempotencyKey) {
        String namespace = request.targetNamespace().trim();
        String auditId = UUID.randomUUID().toString();

        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            String redisKey = IDEMPOTENCY_PREFIX + idempotencyKey.trim();
            Boolean claimed = redisTemplate.opsForValue().setIfAbsent(redisKey, auditId, IDEMPOTENCY_TTL);
            if (Boolean.FALSE.equals(claimed)) {
                String existingAuditId = redisTemplate.opsForValue().get(redisKey);
                if (existingAuditId != null) {
                    AuditJobEntity existing = auditJobRepository.findById(existingAuditId).orElse(null);
                    log.info("Idempotent replay detected for key='{}' -> returning existing auditId={}",
                            idempotencyKey, existingAuditId);
                    return new CreateAuditResponse(
                            existingAuditId,
                            existing != null ? existing.getTargetNamespace() : namespace,
                            existing != null ? existing.getStatus() : "PENDING",
                            true,
                            existing != null ? existing.getRequestedAt().toString() : Instant.now().toString()
                    );
                }
            }
        }

        Instant now = Instant.now();
        AuditJobEntity entity = new AuditJobEntity(auditId, namespace, "PENDING", now);
        auditJobRepository.save(entity);

        AuditRequestedEvent event = new AuditRequestedEvent(auditId, namespace, now.toString());
        rabbitTemplate.convertAndSend(
                RabbitConfig.COMPLIANCE_EXCHANGE,
                RabbitConfig.ROUTING_KEY_REQUESTED,
                event
        );
        log.info("Created auditId={} for namespace='{}' and published AuditRequestedEvent", auditId, namespace);

        return new CreateAuditResponse(auditId, namespace, "PENDING", false, now.toString());
    }

    public AuditDetailResponse getAuditDetails(String auditId) {
        AuditJobEntity job = auditJobRepository.findById(auditId)
                .orElseThrow(() -> new AuditNotFoundException(auditId));

        if ("PENDING".equals(job.getStatus())) {
            return new AuditDetailResponse(
                    job.getAuditId(),
                    job.getTargetNamespace(),
                    job.getStatus(),
                    job.getComplianceScore(),
                    job.getTotalChecks(),
                    job.getPassedChecks(),
                    job.getFailedChecks(),
                    job.getRequestedAt().toString(),
                    null,
                    false,
                    "AUDIT_DB",
                    findingsClientService.getCircuitBreakerState(),
                    null,
                    List.of()
            );
        }

        FindingsClientService.FindingsFetchResult fetch = findingsClientService.fetchFindings(auditId);
        CachedFindingsSnapshot snap = fetch.snapshot();

        return new AuditDetailResponse(
                job.getAuditId(),
                job.getTargetNamespace(),
                job.getStatus(),
                snap != null ? snap.complianceScore() : job.getComplianceScore(),
                snap != null ? snap.totalChecks() : job.getTotalChecks(),
                snap != null ? snap.passedChecks() : job.getPassedChecks(),
                snap != null ? snap.failedChecks() : job.getFailedChecks(),
                job.getRequestedAt().toString(),
                job.getCompletedAt() != null ? job.getCompletedAt().toString() : null,
                fetch.degraded(),
                fetch.dataSource(),
                fetch.circuitBreakerState(),
                fetch.degradedReason(),
                snap != null ? snap.findings() : List.of()
        );
    }

    public List<AuditSummaryResponse> listRecentAudits() {
        return auditJobRepository.findTop25ByOrderByRequestedAtDesc().stream()
                .map(job -> new AuditSummaryResponse(
                        job.getAuditId(),
                        job.getTargetNamespace(),
                        job.getStatus(),
                        job.getComplianceScore(),
                        job.getTotalChecks(),
                        job.getPassedChecks(),
                        job.getFailedChecks(),
                        job.getRequestedAt().toString(),
                        job.getCompletedAt() != null ? job.getCompletedAt().toString() : null
                ))
                .toList();
    }
}
