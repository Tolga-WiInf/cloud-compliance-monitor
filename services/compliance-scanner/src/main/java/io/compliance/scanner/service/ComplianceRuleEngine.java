package io.compliance.scanner.service;

import io.compliance.scanner.model.ComplianceFindingEntity;
import io.fabric8.kubernetes.api.model.Container;
import io.fabric8.kubernetes.api.model.PodSecurityContext;
import io.fabric8.kubernetes.api.model.PodSpec;
import io.fabric8.kubernetes.api.model.ResourceRequirements;
import io.fabric8.kubernetes.api.model.SecurityContext;
import io.fabric8.kubernetes.api.model.Service;
import io.fabric8.kubernetes.api.model.apps.Deployment;
import io.fabric8.kubernetes.client.KubernetesClient;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class ComplianceRuleEngine {

    private static final Logger log = LoggerFactory.getLogger(ComplianceRuleEngine.class);

    private final KubernetesClient k8sClient;
    private final TargetProbeService targetProbeService;

    public ComplianceRuleEngine(KubernetesClient k8sClient, TargetProbeService targetProbeService) {
        this.k8sClient = k8sClient;
        this.targetProbeService = targetProbeService;
    }

    public List<ComplianceFindingEntity> scanNamespace(String auditId, String targetNamespace) {
        List<Deployment> deployments = k8sClient.apps().deployments()
                .inNamespace(targetNamespace)
                .list()
                .getItems()
                .stream()
                .sorted(Comparator.comparing(d -> d.getMetadata().getName()))
                .toList();

        Map<String, Service> servicesByName = k8sClient.services()
                .inNamespace(targetNamespace)
                .list()
                .getItems()
                .stream()
                .collect(Collectors.toMap(s -> s.getMetadata().getName(), s -> s, (a, b) -> a));

        log.info("Audit {}: discovered {} deployments and {} services in namespace '{}'",
                auditId, deployments.size(), servicesByName.size(), targetNamespace);

        List<ComplianceFindingEntity> findings = new ArrayList<>();

        for (Deployment deployment : deployments) {
            String workloadName = deployment.getMetadata().getName();
            PodSpec podSpec = deployment.getSpec().getTemplate().getSpec();
            PodSecurityContext podSc = podSpec.getSecurityContext();
            List<Container> containers = podSpec.getContainers();
            Container primary = containers.isEmpty() ? null : containers.get(0);

            if (primary == null) {
                continue;
            }

            findings.add(checkNonRoot(auditId, workloadName, primary, podSc));
            findings.add(checkReadOnlyRootFs(auditId, workloadName, primary));
            findings.add(checkResourceGovernance(auditId, workloadName, primary));
            findings.add(checkImagePinningAndEndpoint(auditId, targetNamespace, workloadName, deployment, primary, servicesByName.get(workloadName)));
        }

        return findings;
    }

    private ComplianceFindingEntity checkNonRoot(String auditId, String workloadName, Container c, PodSecurityContext podSc) {
        SecurityContext sc = c.getSecurityContext();
        boolean containerNonRoot = sc != null && Boolean.TRUE.equals(sc.getRunAsNonRoot());
        boolean podNonRoot = podSc != null && Boolean.TRUE.equals(podSc.getRunAsNonRoot());
        boolean passed = containerNonRoot || podNonRoot;

        return new ComplianceFindingEntity(
                UUID.randomUUID().toString(),
                auditId,
                "CIS-K8S-01",
                workloadName,
                "HIGH",
                passed ? "PASS" : "FAIL",
                passed
                        ? "Container runs with securityContext.runAsNonRoot=true."
                        : "Container does not enforce runAsNonRoot=true (potential root execution).",
                passed
                        ? "No action required."
                        : "Set securityContext.runAsNonRoot: true and a non-zero runAsUser in the Deployment spec."
        );
    }

    private ComplianceFindingEntity checkReadOnlyRootFs(String auditId, String workloadName, Container c) {
        SecurityContext sc = c.getSecurityContext();
        boolean passed = sc != null && Boolean.TRUE.equals(sc.getReadOnlyRootFilesystem());

        return new ComplianceFindingEntity(
                UUID.randomUUID().toString(),
                auditId,
                "CIS-K8S-02",
                workloadName,
                "MEDIUM",
                passed ? "PASS" : "FAIL",
                passed
                        ? "Container uses an immutable root filesystem (readOnlyRootFilesystem=true)."
                        : "Container root filesystem is writable (readOnlyRootFilesystem is false or unset).",
                passed
                        ? "No action required."
                        : "Enable securityContext.readOnlyRootFilesystem: true and mount emptyDir volumes for temp paths."
        );
    }

    private ComplianceFindingEntity checkResourceGovernance(String auditId, String workloadName, Container c) {
        ResourceRequirements res = c.getResources();
        boolean hasReq = res != null && res.getRequests() != null
                && res.getRequests().containsKey("cpu")
                && res.getRequests().containsKey("memory");
        boolean hasLim = res != null && res.getLimits() != null
                && res.getLimits().containsKey("cpu")
                && res.getLimits().containsKey("memory");
        boolean passed = hasReq && hasLim;

        return new ComplianceFindingEntity(
                UUID.randomUUID().toString(),
                auditId,
                "CIS-K8S-03",
                workloadName,
                "MEDIUM",
                passed ? "PASS" : "FAIL",
                passed
                        ? "CPU and memory requests and limits are properly configured."
                        : "Missing CPU/memory requests or limits (Noisy-Neighbor / DoS risk).",
                passed
                        ? "No action required."
                        : "Define explicit resources.requests and resources.limits for both cpu and memory."
        );
    }

    private ComplianceFindingEntity checkImagePinningAndEndpoint(
            String auditId,
            String targetNamespace,
            String workloadName,
            Deployment deployment,
            Container c,
            Service service) {

        String image = c.getImage() == null ? "" : c.getImage().trim();
        boolean pinnedImage = image.contains(":") && !image.endsWith(":latest");

        String probePath = "/";
        if (deployment.getMetadata().getAnnotations() != null
                && deployment.getMetadata().getAnnotations().containsKey("compliance.monitor/probe-path")) {
            probePath = deployment.getMetadata().getAnnotations().get("compliance.monitor/probe-path");
        }

        int port = 8080;
        if (service != null && service.getSpec() != null && service.getSpec().getPorts() != null && !service.getSpec().getPorts().isEmpty()) {
            port = service.getSpec().getPorts().get(0).getPort();
        }

        String probeUrl = "http://" + workloadName + "." + targetNamespace + ".svc.cluster.local:" + port + probePath;
        TargetProbeService.ProbeOutcome outcome = service != null
                ? targetProbeService.probe(workloadName, probeUrl)
                : new TargetProbeService.ProbeOutcome(false, 0, false, "No matching ClusterIP service found");

        String status;
        String message;
        String remediation;

        if (!pinnedImage) {
            status = "FAIL";
            message = "Mutable image tag detected ('" + image + "'). Probe result: " + outcome.detail();
            remediation = "Pin container images to an immutable version tag or SHA256 digest instead of :latest.";
        } else if (!outcome.reachable()) {
            status = "ERROR";
            message = "Image '" + image + "' is pinned, but endpoint probe failed: " + outcome.detail();
            remediation = "Investigate target availability, timeouts, and readiness configuration for " + workloadName + ".";
        } else {
            status = "PASS";
            message = "Pinned image ('" + image + "') verified and endpoint reachable: " + outcome.detail();
            remediation = "No action required.";
        }

        return new ComplianceFindingEntity(
                UUID.randomUUID().toString(),
                auditId,
                "CIS-K8S-04",
                workloadName,
                "HIGH",
                status,
                message,
                remediation
        );
    }
}
