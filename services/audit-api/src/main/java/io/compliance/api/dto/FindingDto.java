package io.compliance.api.dto;

public record FindingDto(
        String findingId,
        String ruleId,
        String workloadName,
        String severity,
        String status,
        String message,
        String remediationHint
) {}
