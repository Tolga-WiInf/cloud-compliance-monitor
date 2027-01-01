package io.compliance.api.grpc;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.compliance.api.dto.CachedFindingsSnapshot;
import io.compliance.api.dto.FindingDto;
import io.compliance.proto.ComplianceFindingsServiceGrpc;
import io.compliance.proto.GetFindingsRequest;
import io.compliance.proto.GetFindingsResponse;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

@Service
public class FindingsClientService {

    private static final Logger log = LoggerFactory.getLogger(FindingsClientService.class);
    private static final String CACHE_PREFIX = "findings:cache:";
    private static final Duration CACHE_TTL = Duration.ofHours(24);

    public record FindingsFetchResult(
            CachedFindingsSnapshot snapshot,
            boolean degraded,
            String dataSource,
            String circuitBreakerState,
            String degradedReason
    ) {}

    private static class FindingsNotFoundException extends RuntimeException {
        FindingsNotFoundException(String message) {
            super(message);
        }
    }

    private final ManagedChannel channel;
    private final ComplianceFindingsServiceGrpc.ComplianceFindingsServiceBlockingStub blockingStub;
    private final long timeoutMs;
    private final CircuitBreaker circuitBreaker;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public FindingsClientService(
            @Value("${grpc.scanner.host:compliance-scanner}") String host,
            @Value("${grpc.scanner.port:9090}") int port,
            @Value("${grpc.scanner.timeout-ms:2500}") long timeoutMs,
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper) {
        this.timeoutMs = timeoutMs;
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.channel = ManagedChannelBuilder.forAddress(host, port)
                .usePlaintext()
                .build();
        this.blockingStub = ComplianceFindingsServiceGrpc.newBlockingStub(this.channel);

        CircuitBreakerConfig cbConfig = CircuitBreakerConfig.custom()
                .slidingWindowSize(4)
                .minimumNumberOfCalls(2)
                .failureRateThreshold(50.0f)
                .waitDurationInOpenState(Duration.ofSeconds(20))
                .permittedNumberOfCallsInHalfOpenState(2)
                .ignoreExceptions(FindingsNotFoundException.class)
                .build();
        this.circuitBreaker = CircuitBreaker.of("scanner-grpc", cbConfig);
        this.circuitBreaker.getEventPublisher().onStateTransition(event ->
                log.warn("gRPC CircuitBreaker state transition: {}", event.getStateTransition()));
    }

    public FindingsFetchResult fetchFindings(String auditId) {
        try {
            CachedFindingsSnapshot live = circuitBreaker.executeSupplier(() -> callGrpcLive(auditId));
            writeCache(auditId, live);
            return new FindingsFetchResult(live, false, "LIVE_GRPC", circuitBreaker.getState().name(), null);
        } catch (FindingsNotFoundException ex) {
            return new FindingsFetchResult(null, false, "AUDIT_DB", circuitBreaker.getState().name(), null);
        } catch (CallNotPermittedException ex) {
            log.warn("CircuitBreaker OPEN for auditId={} - serving Redis stale cache fallback", auditId);
            return fallbackFromRedis(auditId, "CircuitBreaker OPEN (compliance-scanner unavailable)");
        } catch (Exception ex) {
            log.warn("gRPC call failed for auditId={} ({}) - serving Redis stale cache fallback", auditId, ex.getMessage());
            return fallbackFromRedis(auditId, "gRPC scanner error: " + ex.getMessage());
        }
    }

    public void warmCache(String auditId) {
        try {
            CachedFindingsSnapshot live = callGrpcLive(auditId);
            writeCache(auditId, live);
            log.info("Pre-warmed Redis findings cache for auditId={}", auditId);
        } catch (Exception ex) {
            log.debug("Could not pre-warm Redis cache for auditId={}: {}", auditId, ex.getMessage());
        }
    }

    public String getCircuitBreakerState() {
        return circuitBreaker.getState().name();
    }

    private CachedFindingsSnapshot callGrpcLive(String auditId) {
        try {
            GetFindingsResponse response = blockingStub
                    .withDeadlineAfter(timeoutMs, TimeUnit.MILLISECONDS)
                    .getFindingsByAuditId(GetFindingsRequest.newBuilder().setAuditId(auditId).build());

            List<FindingDto> findings = response.getFindingsList().stream()
                    .map(f -> new FindingDto(
                            f.getFindingId(),
                            f.getRuleId(),
                            f.getWorkloadName(),
                            f.getSeverity().name().replace("SEVERITY_", ""),
                            f.getStatus().name().replace("CHECK_STATUS_", ""),
                            f.getMessage(),
                            f.getRemediationHint()
                    ))
                    .toList();

            return new CachedFindingsSnapshot(
                    response.getAuditId(),
                    response.getTargetNamespace(),
                    response.getComplianceScore(),
                    response.getTotalChecks(),
                    response.getPassedChecks(),
                    response.getFailedChecks(),
                    response.getScannedAtIso(),
                    findings
            );
        } catch (StatusRuntimeException ex) {
            if (ex.getStatus().getCode() == Status.Code.NOT_FOUND) {
                throw new FindingsNotFoundException(ex.getMessage());
            }
            throw ex;
        }
    }

    private void writeCache(String auditId, CachedFindingsSnapshot snapshot) {
        try {
            String json = objectMapper.writeValueAsString(snapshot);
            redisTemplate.opsForValue().set(CACHE_PREFIX + auditId, json, CACHE_TTL);
        } catch (Exception ex) {
            log.warn("Failed to write findings snapshot to Redis for auditId={}: {}", auditId, ex.getMessage());
        }
    }

    private FindingsFetchResult fallbackFromRedis(String auditId, String reason) {
        Optional<CachedFindingsSnapshot> cached = readCache(auditId);
        if (cached.isPresent()) {
            return new FindingsFetchResult(
                    cached.get(),
                    true,
                    "REDIS_STALE_CACHE",
                    circuitBreaker.getState().name(),
                    reason
            );
        }
        return new FindingsFetchResult(
                null,
                true,
                "AUDIT_DB_SUMMARY_ONLY",
                circuitBreaker.getState().name(),
                reason + " (no cached snapshot available yet)"
        );
    }

    private Optional<CachedFindingsSnapshot> readCache(String auditId) {
        try {
            String json = redisTemplate.opsForValue().get(CACHE_PREFIX + auditId);
            if (json == null || json.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(objectMapper.readValue(json, CachedFindingsSnapshot.class));
        } catch (Exception ex) {
            log.warn("Failed to read findings snapshot from Redis for auditId={}: {}", auditId, ex.getMessage());
            return Optional.empty();
        }
    }

    @PreDestroy
    public void shutdown() {
        channel.shutdown();
        try {
            if (!channel.awaitTermination(5, TimeUnit.SECONDS)) {
                channel.shutdownNow();
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            channel.shutdownNow();
        }
    }
}
