param(
    [string]$BaseUrl = "http://localhost:8080",
    [switch]$SkipChaos
)

$ErrorActionPreference = "Stop"

function Write-Section([string]$Title) {
    Write-Host ""
    Write-Host "============================================================" -ForegroundColor Cyan
    Write-Host " $Title" -ForegroundColor Cyan
    Write-Host "============================================================" -ForegroundColor Cyan
}

# 0. Preflight Check
Write-Section "0. Preflight Check (audit-api health)"
try {
    $health = Invoke-RestMethod -Method Get -Uri "$BaseUrl/actuator/health" -TimeoutSec 5
    Write-Host "audit-api status: $($health.status)" -ForegroundColor Green
} catch {
    Write-Host "ERROR: $BaseUrl is not reachable." -ForegroundColor Red
    Write-Host "Start port-forward in a second terminal first:" -ForegroundColor Yellow
    Write-Host "  kubectl port-forward -n compliance-system svc/audit-api 8080:8080" -ForegroundColor Yellow
    exit 1
}

# 1. Least-Privilege RBAC Check
Write-Section "1. Security by Design: Least-Privilege RBAC Check"
$sa = "system:serviceaccount:compliance-system:compliance-scanner-sa"
$checks = @(
    @{ Action = "list pods";    Ns = "target-zone"; Expected = "yes" },
    @{ Action = "delete pods";  Ns = "target-zone"; Expected = "no"  },
    @{ Action = "list secrets"; Ns = "target-zone"; Expected = "no"  },
    @{ Action = "list pods";    Ns = "kube-system"; Expected = "no"  }
)
foreach ($c in $checks) {
    $parts = $c.Action.Split(" ")
    $res = (& kubectl auth can-i $parts[0] $parts[1] -n $c.Ns --as=$sa 2>&1) | Out-String
    $res = $res.Trim()
    $ok = ($res -eq $c.Expected)
    $color = if ($ok) { "Green" } else { "Red" }
    Write-Host ("  {0,-14} in {1,-12} -> {2,-3} (expected: {3})" -f $c.Action, $c.Ns, $res, $c.Expected) -ForegroundColor $color
}

# 2. Async Audit & Redis Idempotency
Write-Section "2. Async Audit Start & Redis Idempotency"
$idemKey = "demo-run-" + (Get-Date -Format "yyyyMMdd-HHmmss")
$headers = @{ "Idempotency-Key" = $idemKey }
$body = @{ targetNamespace = "target-zone" } | ConvertTo-Json

$r1 = Invoke-RestMethod -Method Post -Uri "$BaseUrl/v1/audits" -Headers $headers -ContentType "application/json" -Body $body
Write-Host ("  Call #1: auditId={0} status={1} idempotentReplay={2}" -f $r1.auditId, $r1.status, $r1.idempotentReplay) -ForegroundColor Green

$r2 = Invoke-RestMethod -Method Post -Uri "$BaseUrl/v1/audits" -Headers $headers -ContentType "application/json" -Body $body
Write-Host ("  Call #2: auditId={0} status={1} idempotentReplay={2}" -f $r2.auditId, $r2.status, $r2.idempotentReplay) -ForegroundColor Green

if ($r1.auditId -ne $r2.auditId -or -not $r2.idempotentReplay) {
    throw "Idempotency verification failed!"
}

# 3. Poll until COMPLETED & Live gRPC Read
Write-Section "3. E2E Compliance Scan & Live gRPC Read"
$detail = $null
for ($i = 1; $i -le 15; $i++) {
    $detail = Invoke-RestMethod -Method Get -Uri "$BaseUrl/v1/audits/$($r1.auditId)"
    if ($detail.status -ne "PENDING") { break }
    Start-Sleep -Seconds 2
}

$detail | Select-Object auditId, targetNamespace, status, complianceScore, totalChecks, passedChecks, failedChecks, degraded, dataSource, circuitBreakerState | Format-List
Write-Host "Findings summary:" -ForegroundColor Yellow
$detail.findings | Select-Object workloadName, ruleId, severity, status | Format-Table -AutoSize

# 4. RFC 9457 Problem Details (404)
Write-Section "4. RFC 9457 Problem Details (HTTP 404)"
try {
    Invoke-RestMethod -Method Get -Uri "$BaseUrl/v1/audits/non-existent-id" | Out-Null
} catch {
    $statusCode = [int]$_.Exception.Response.StatusCode
    $problemBody = $_.ErrorDetails.Message
    if ([string]::IsNullOrWhiteSpace($problemBody) -and $_.Exception.Response) {
        $stream = $_.Exception.Response.GetResponseStream()
        if ($stream) {
            $reader = New-Object System.IO.StreamReader($stream)
            $problemBody = $reader.ReadToEnd()
            $reader.Close()
        }
    }
    Write-Host "  HTTP Status: $statusCode" -ForegroundColor Green
    Write-Host "  RFC 9457 Body: $problemBody" -ForegroundColor Gray
}

if ($SkipChaos) {
    Write-Host "`nChaos tests skipped (-SkipChaos)." -ForegroundColor Yellow
    exit 0
}

# 5. Chaos Test A: Poison Pill -> RabbitMQ DLQ
Write-Section "5. Chaos Test A: Poison-Pill -> RabbitMQ DLQ (audit.dlq)"
$poisonBody = @{ targetNamespace = "poison-pill" } | ConvertTo-Json
$poison = Invoke-RestMethod -Method Post -Uri "$BaseUrl/v1/audits" -ContentType "application/json" -Body $poisonBody
Write-Host "  Triggered poison-pill auditId=$($poison.auditId) - waiting 8s for 3 retries + DLQ routing..."
Start-Sleep -Seconds 8
$dlqLogs = kubectl logs deployment/compliance-scanner -n compliance-system --tail=25 | Select-String -Pattern $poison.auditId
$dlqLogs | ForEach-Object { Write-Host "  $_" -ForegroundColor Gray }

# 6. Chaos Test B: Scanner Outage -> Circuit Breaker & Redis Stale-Read Fallback
Write-Section "6. Chaos Test B: Graceful Degradation (Scanner replicas=0 -> Redis Stale Cache)"
kubectl scale deployment/compliance-scanner -n compliance-system --replicas=0 | Out-Null
Start-Sleep -Seconds 5

$fallback = Invoke-RestMethod -Method Get -Uri "$BaseUrl/v1/audits/$($r1.auditId)"
$fallback | Select-Object auditId, status, degraded, dataSource, circuitBreakerState, degradedReason | Format-List

# 7. Recovery
Write-Section "7. Recovery: Scaling compliance-scanner back to 1 replica"
kubectl scale deployment/compliance-scanner -n compliance-system --replicas=1 | Out-Null
kubectl rollout status deployment/compliance-scanner -n compliance-system --timeout=180s
Write-Host "`nE2E & Chaos Demo completed successfully." -ForegroundColor Green
