package io.compliance.api.api;

import io.compliance.api.dto.AuditDetailResponse;
import io.compliance.api.dto.AuditSummaryResponse;
import io.compliance.api.dto.CreateAuditRequest;
import io.compliance.api.dto.CreateAuditResponse;
import io.compliance.api.service.AuditOrchestrationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1/audits")
@Tag(name = "Compliance Audits", description = "Asynchronous Kubernetes Compliance Audit Orchestration")
public class AuditController {

    private final AuditOrchestrationService orchestrationService;

    public AuditController(AuditOrchestrationService orchestrationService) {
        this.orchestrationService = orchestrationService;
    }

    @PostMapping
    @Operation(summary = "Trigger a new asynchronous compliance audit for a target Kubernetes namespace")
    public ResponseEntity<CreateAuditResponse> createAudit(
            @Valid @RequestBody CreateAuditRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        CreateAuditResponse response = orchestrationService.createAudit(request, idempotencyKey);
        return ResponseEntity
                .accepted()
                .location(URI.create("/v1/audits/" + response.auditId()))
                .body(response);
    }

    @GetMapping("/{auditId}")
    @Operation(summary = "Get audit status and detailed CIS compliance findings (gRPC live read with Redis fallback)")
    public ResponseEntity<AuditDetailResponse> getAudit(@PathVariable String auditId) {
        return ResponseEntity.ok(orchestrationService.getAuditDetails(auditId));
    }

    @GetMapping
    @Operation(summary = "List the 25 most recent compliance audits")
    public ResponseEntity<List<AuditSummaryResponse>> listAudits() {
        return ResponseEntity.ok(orchestrationService.listRecentAudits());
    }
}
