package io.compliance.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record CreateAuditRequest(
        @NotBlank(message = "targetNamespace must not be blank")
        @Pattern(
                regexp = "^[a-z0-9]([-a-z0-9]*[a-z0-9])?$",
                message = "targetNamespace must be a valid DNS-1123 Kubernetes namespace label"
        )
        String targetNamespace
) {}
