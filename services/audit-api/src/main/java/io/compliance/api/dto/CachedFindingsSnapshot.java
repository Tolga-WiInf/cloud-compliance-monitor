package io.compliance.api.dto;

import java.util.List;

public record CachedFindingsSnapshot(
        String auditId,
        String targetNamespace,
        int complianceScore,
        int totalChecks,
        int passedChecks,
        int failedChecks,
        String scannedAtIso,
        List<FindingDto> findings
) {}
