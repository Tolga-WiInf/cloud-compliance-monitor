# Systemarchitektur: Automated Cloud Compliance & Risk Monitor

## 1. Systemkontext & Scope

Der **Automated Cloud Compliance & Risk Monitor** ist eine cloud-native, ereignisgesteuerte Plattform zur automatisierten Prüfung von Kubernetes-Workloads auf Sicherheits- und Konfigurationsrisiken (IT-Audit / Risk Consulting, angelehnt an CIS Kubernetes Benchmark & BSI IT-Grundschutz).

### In-Scope (MVP)
* **Asynchrone Audit-Orchestrierung:** Annahme von Audit-Aufträgen via REST (`POST /v1/audits` → `202 Accepted`), Idempotenz über `Idempotency-Key` (Redis) und standardisierte Fehlerbehandlung nach **RFC 9457** (`application/problem+json`).
* **Automatisierte Compliance-Checks (4 Kernregeln im Namespace `target-zone`):**
  1. `CIS-K8S-01` (**Non-Root Execution**): Container läuft mit `securityContext.runAsNonRoot: true`.
  2. `CIS-K8S-02` (**Immutable Root FS**): Container nutzt `readOnlyRootFilesystem: true`.
  3. `CIS-K8S-03` (**Resource Governance**): CPU- und Memory-`requests` & `limits` sind gesetzt (Schutz vor Noisy-Neighbor / DoS).
  4. `CIS-K8S-04` (**Image Pinning & Endpoint Probe**): Kein veränderlicher `:latest`-Tag sowie aktiver HTTP-Health/Header-Check gegen den Target-Service (inkl. *Flaky Target* für Resilienz-Tests).
* **Design for Failure:** Entkopplung über RabbitMQ inkl. Dead-Letter-Queue (DLQ nach 3 Retries), Resilience4j (Timeouts, Exponential Backoff + Jitter, Circuit Breaker) sowie **Graceful Degradation** (Stale-Read-Fallback über Redis bei Ausfall des Scanners).
* **Infrastructure as Code (IaC) & Cloud-Neutralität:** Wiederverwendbares Terraform-Modul für reproduzierbare Test-Targets, Read-Only-RBAC (Least Privilege), strikte 12-Factor-App-Konformität und 100 % Open-Source-Stack auf lokalem Kubernetes (`kind`).

### Out-of-Scope (bewusste Abgrenzung)
* **Kein Auto-Remediation:** Das System identifiziert und protokolliert Risiken (*Read-Only Audit*), greift aber nicht schreibend in produktive Kunden-Workloads ein (Trennung von Prüfung und Betrieb gemäß Audit-Prinzipien).
* **Kein Multi-Tenant-IAM / OIDC-Provider:** Fokus liegt auf Systemarchitektur, Resilienz und Cluster-RBAC; externe Nutzer-Authentifizierung ist im MVP ausgeklammert.
* **Keine Hyperscaler-spezifischen Dienste:** Bewusster Verzicht auf AWS Config, Azure Policy oder GCP SCC zur Vermeidung von Vendor Lock-in.
* **Kein Custom-Web-Frontend:** Interaktion erfolgt über dokumentierte REST-API (OpenAPI 3.0 / Swagger UI) und `curl`/Postman-Skripte.

---

## 2. Quantifizierte Service Level Objectives (SLOs)

| SLI (Messgröße) | SLO-Zielwert | Messkontext & Begründung |
| :--- | :--- | :--- |
| **API-Verfügbarkeit** | `99,9 %` / Monat | Entspricht ~43,8 Min. Error Budget pro Monat für `audit-api` (2 Replicas + Readiness Probes). |
| **Write-Latenz (`POST /v1/audits`)** | `p95 < 150 ms` (`p99 < 300 ms`) | Durch sofortige Entkopplung via RabbitMQ (`202 Accepted`) bleibt die API von Scan-Laufzeiten unabhängig. |
| **Read-Latenz (`GET /v1/audits/{id}`)** | `p95 < 250 ms` (Normal)<br>`p95 < 50 ms` (Redis-Fallback) | Synchroner gRPC-Read zum `compliance-scanner`; bei offenem Circuit Breaker sofortige Antwort aus dem Redis-Cache (`degraded: true`). |
| **End-to-End-Scan-Dauer** | `p95 < 10 s` | Für einen Namespace mit ≤ 20 Workloads (K8s-API-Abfrage + parallele HTTP-Probes mit 2s-Timeout). |
| **Job-Zuverlässigkeit (Durability)** | `0 %` stiller Job-Verlust | Persistente RabbitMQ-Queues + Manual Ack; nicht verarbeitbare Jobs (*Poison Pills*) landen nach 3 Retries deterministisch in der DLQ. |

---

## 3. Back-of-the-Envelope-Kapazitätsrechnung

**Ziel-Szenario (mittelständisches Enterprise- / Consulting-Umfeld):**
* **500 überwachte Namespaces** mit durchschnittlich **20 Workloads** (= **10.000 Workloads** gesamt).
* **Scan-Frequenz:** 1× stündlich pro Namespace → **500 Audits/Stunde** im Mittel (= **12.000 Audits/Tag** bzw. **4,38 Mio. Audits/Jahr**).
* **Lastspitzen (Peak-Faktor 3× + Deployment-Bursts):** ~1.500 Audits/Stunde Dauer-Peak (~0,42 Jobs/s) sowie kurzzeitige CI/CD-Bursts bis **10 Requests/s**.

### Speicherbedarf (Database-per-Service)
1. **`audit_db` (PostgreSQL, Owner: `audit-api`):**
   * ~1 KB pro Audit-Metadatensatz (UUID, Namespace, Status, Timestamps, Summary).
   * $4,38 \times 10^6 \times 1\text{ KB} \approx 4,38\text{ GB/Jahr}$ → inkl. ~2× Index-/WAL-Overhead **~9 GB/Jahr**.
2. **`findings_db` (PostgreSQL, Owner: `compliance-scanner`):**
   * 20 Workloads × 4 Checks = **80 Findings/Audit** × ~0,5 KB = **40 KB/Audit**.
   * $4,38 \times 10^6 \times 40\text{ KB} \approx 175,2\text{ GB/Jahr}$ netto.
   * **Architektur-Konsequenz:** Hot-Retention von **90 Tagen** auf SSD (~43 GB netto bzw. **~85 GB inkl. Indizes**) + zeitbasierte Partitionierung / Kaltarchivierung älterer Audit-Nachweise.
3. **Redis (Cache & Idempotenz):**
   * TTL von 24 Std. für Idempotency-Keys & Stale-Read-Snapshots: 12.000 Audits × ~40 KB ≈ **~480 MB RAM** (im MVP-Cluster reichen 128–256 MiB Limit).

### Compute & Skalierung
* **JVM-Footprint (Java 21 JRE, Multi-Stage Non-Root):** ~256–512 MiB RAM pro Pod.
* **`audit-api`:** 2 Replicas genügen für >100 req/s (stateless, reine DB-/Redis-/Broker-I/O).
* **`compliance-scanner`:** Horizontal skalierbar via **HPA (1–4 Replicas)** als *Competing Consumers* auf der RabbitMQ-Queue, um Deployment-Bursts und langsame Targets abzufedern.

---

## 4. C4-Container-Diagramm (ohne Magic Arrows)

```mermaid
flowchart TB
    Auditor(["IT-Auditor / CI-Pipeline<br/>(Externer Akteur)"])

    subgraph Platform["Kubernetes Namespace: compliance-system"]
        API["audit-api<br/>(Java 21 / Spring Boot 3)<br/>REST-Fassade, Idempotenz,<br/>Circuit Breaker und Fallback"]
        Scanner["compliance-scanner<br/>(Java 21 / Spring Boot 3)<br/>Async Worker, Rule Engine,<br/>gRPC Read Server"]

        AuditDB[("audit_db<br/>(PostgreSQL 16)<br/>Audit-Metadaten und Status")]
        FindingsDB[("findings_db<br/>(PostgreSQL 16)<br/>Detail-Findings und Risiko-Scores")]
        Redis[("Redis 7<br/>(In-Memory Store)<br/>Idempotency Keys und Stale Cache")]
        Broker[["RabbitMQ<br/>(Message Broker)<br/>audit.requests, audit.results,<br/>audit.dlq"]]
    end

    K8sAPI["Kubernetes API Server<br/>(Control Plane / Read-Only RBAC)"]

    subgraph TargetZone["Kubernetes Namespace: target-zone (via Terraform IaC)"]
        TargetStd["Standard-Workloads<br/>(Compliant + Non-Compliant)"]
        TargetFlaky["Flaky Target<br/>(Latenz- und Fehler-Simulation)"]
    end

    Auditor -->|"HTTPS / REST JSON (Port 8080)<br/>POST /v1/audits (Idempotency-Key)<br/>GET /v1/audits/{id}"| API

    API -->|"JDBC / TCP (Port 5432)<br/>Read/Write Audit-Status"| AuditDB
    API -->|"RESP / TCP (Port 6379)<br/>Check Idempotency-Key und<br/>Read/Write Stale Findings Cache"| Redis
    API -->|"AMQP 0-9-1 / TCP (Port 5672)<br/>Publish: AuditRequested"| Broker
    Broker -->|"AMQP 0-9-1 / TCP (Port 5672)<br/>Consume: AuditCompleted"| API

    API -->|"gRPC / HTTP2 Protobuf (Port 9090)<br/>GetFindingsByAuditId<br/>(Timeout + Circuit Breaker)"| Scanner

    Broker -->|"AMQP 0-9-1 / TCP (Port 5672)<br/>Consume: AuditRequested<br/>(Manual Ack, 3 Retries -> DLQ)"| Scanner
    Scanner -->|"AMQP 0-9-1 / TCP (Port 5672)<br/>Publish: AuditCompleted"| Broker
    Scanner -->|"JDBC / TCP (Port 5432)<br/>Write/Read Compliance Findings"| FindingsDB

    Scanner -->|"HTTPS / K8s REST API (Port 443)<br/>List Pods und Deployments (Read-Only)"| K8sAPI
    Scanner -->|"HTTP / TCP (Port 8080)<br/>Health- und Header-Probe"| TargetStd
    Scanner -->|"HTTP / TCP (Port 8080)<br/>Probe (Timeout + Backoff/Jitter + CB)"| TargetFlaky
```
