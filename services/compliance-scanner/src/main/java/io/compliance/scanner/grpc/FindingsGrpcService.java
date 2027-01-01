package io.compliance.scanner.grpc;

import io.compliance.proto.CheckStatus;
import io.compliance.proto.ComplianceFinding;
import io.compliance.proto.ComplianceFindingsServiceGrpc;
import io.compliance.proto.GetFindingsRequest;
import io.compliance.proto.GetFindingsResponse;
import io.compliance.proto.Severity;
import io.compliance.scanner.model.ComplianceFindingEntity;
import io.compliance.scanner.model.ScanReportEntity;
import io.compliance.scanner.repository.ComplianceFindingRepository;
import io.compliance.scanner.repository.ScanReportRepository;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class FindingsGrpcService extends ComplianceFindingsServiceGrpc.ComplianceFindingsServiceImplBase {

    private static final Logger log = LoggerFactory.getLogger(FindingsGrpcService.class);

    private final ScanReportRepository reportRepository;
    private final ComplianceFindingRepository findingRepository;

    public FindingsGrpcService(ScanReportRepository reportRepository,
                               ComplianceFindingRepository findingRepository) {
        this.reportRepository = reportRepository;
        this.findingRepository = findingRepository;
    }

    @Override
    public void getFindingsByAuditId(GetFindingsRequest request,
                                     StreamObserver<GetFindingsResponse> responseObserver) {
        String auditId = request.getAuditId();
        log.info("gRPC GetFindingsByAuditId called for auditId={}", auditId);

        Optional<ScanReportEntity> reportOpt = reportRepository.findById(auditId);
        if (reportOpt.isEmpty()) {
            responseObserver.onError(
                    Status.NOT_FOUND
                            .withDescription("No findings stored for auditId: " + auditId)
                            .asRuntimeException()
            );
            return;
        }

        ScanReportEntity report = reportOpt.get();
        List<ComplianceFindingEntity> entities =
                findingRepository.findByAuditIdOrderByWorkloadNameAscRuleIdAsc(auditId);

        GetFindingsResponse.Builder responseBuilder = GetFindingsResponse.newBuilder()
                .setAuditId(report.getAuditId())
                .setTargetNamespace(report.getTargetNamespace())
                .setComplianceScore(report.getComplianceScore())
                .setTotalChecks(report.getTotalChecks())
                .setPassedChecks(report.getPassedChecks())
                .setFailedChecks(report.getFailedChecks())
                .setScannedAtIso(report.getScannedAt().toString());

        for (ComplianceFindingEntity entity : entities) {
            responseBuilder.addFindings(
                    ComplianceFinding.newBuilder()
                            .setFindingId(entity.getFindingId())
                            .setRuleId(entity.getRuleId())
                            .setWorkloadName(entity.getWorkloadName())
                            .setSeverity(mapSeverity(entity.getSeverity()))
                            .setStatus(mapStatus(entity.getStatus()))
                            .setMessage(entity.getMessage())
                            .setRemediationHint(entity.getRemediationHint())
                            .build()
            );
        }

        responseObserver.onNext(responseBuilder.build());
        responseObserver.onCompleted();
    }

    private Severity mapSeverity(String severity) {
        return switch (severity) {
            case "LOW" -> Severity.SEVERITY_LOW;
            case "MEDIUM" -> Severity.SEVERITY_MEDIUM;
            case "HIGH" -> Severity.SEVERITY_HIGH;
            case "CRITICAL" -> Severity.SEVERITY_CRITICAL;
            default -> Severity.SEVERITY_UNSPECIFIED;
        };
    }

    private CheckStatus mapStatus(String status) {
        return switch (status) {
            case "PASS" -> CheckStatus.CHECK_STATUS_PASS;
            case "FAIL" -> CheckStatus.CHECK_STATUS_FAIL;
            case "ERROR" -> CheckStatus.CHECK_STATUS_ERROR;
            default -> CheckStatus.CHECK_STATUS_UNSPECIFIED;
        };
    }
}
