# Automated Cloud Compliance & Risk Monitor

Eine Cloud-neutrale, ereignisgesteuerte Microservice-Plattform auf Kubernetes zur automatisierten Prüfung von Cluster-Workloads gegen Sicherheits- und Governance-Regeln (CIS-K8S). Entwickelt mit **Java 21**, **Spring Boot 3**, **gRPC/Protobuf**, **RabbitMQ**, **PostgreSQL**, **Redis**, **Resilience4j** und **Terraform**.

---

## Architektur-Überblick

Die Plattform trennt die Steuerungsebene (`compliance-system`) strikt von der zu prüfenden Zielumgebung (`target-zone`). Schreibvorgänge laufen asynchron über RabbitMQ, Detailabfragen synchron per gRPC (Schema-first via `proto/compliance.proto`) mit Circuit Breaker und Redis-Stale-Read-Fallback.

```mermaid
flowchart LR
    Client["Client / Swagger UI"] -->|REST / JSON + Idempotency-Key| API["audit-api (2 Replicas)"]

    subgraph CS["Namespace: compliance-system"]
        API --> AuditDB[("audit-db (PostgreSQL)")]
        API <--> Redis[("Redis (Idempotenz & Stale-Cache)")]
        API -->|AuditRequested| RMQ["RabbitMQ (audit.requests / audit.results / audit.dlq)"]
        RMQ -->|Manual ACK / DLQ| Scanner["compliance-scanner (Non-Root, RO-FS)"]
        Scanner -->|AuditCompleted| RMQ
        Scanner --> FindingsDB[("findings-db (PostgreSQL)")]
        API -.->|gRPC :9090 + Circuit Breaker| Scanner
    end

    subgraph TZ["Namespace: target-zone (Terraform IaC)"]
        T1["compliant-app"]
        T2["flaky-target"]
        T3["non-compliant-app"]
    end

    Scanner -->|K8s API Read-Only RBAC & Resilience4j HTTP-Probe| TZ
```

Weiterführende Architektur-Dokumentation (C4-Container, Datenflüsse, SLOs): [docs/architecture/architecture.md](docs/architecture/architecture.md)

---

## Architecture Decision Records (ADRs)

Alle zentralen Architekturentscheidungen und Trade-offs sind als ADRs dokumentiert ([Übersicht](docs/adr/README.md)):

| ADR | Entscheidung | Kernprinzip |
| :--- | :--- | :--- |
| [ADR-0001](docs/adr/0001-microservice-decomposition-and-database-per-service.md) | Microservice-Zerlegung & Database-per-Service | Strikte Datentrennung (`audit_db` vs. `findings_db`), kein Shared-Database-Zugriff |
| [ADR-0002](docs/adr/0002-async-messaging-rabbitmq-and-dlq.md) | Asynchrones Messaging mit RabbitMQ & DLQ | Entkopplung langlebiger Scans, Manual ACK, deterministisches Dead-Lettering (`audit.dlq`) |
| [ADR-0003](docs/adr/0003-polyglot-communication-rest-vs-grpc.md) | Polyglotte Kommunikation (REST vs. gRPC) | REST/JSON + OpenAPI + RFC 9457 extern; Schema-first gRPC ([`compliance.proto`](proto/compliance.proto)) intern |
| [ADR-0004](docs/adr/0004-resilience-and-graceful-degradation.md) | Resilienz & Graceful Degradation | Resilience4j Retry (Exponential Backoff + Jitter), Circuit Breaker & Redis-Stale-Read-Fallback |
| [ADR-0005](docs/adr/0005-cloud-neutral-iac-and-security-by-design.md) | Cloud-neutrale IaC & Security by Design | Terraform für `target-zone`, Non-Root (`UID 1001`), Read-Only Root-FS, Least-Privilege RBAC |

---

## Geprüfte Compliance-Regeln (Rule Engine)

Der `compliance-scanner` liest Deployments und Services in `target-zone` über einen minimal berechtigten ServiceAccount ([`05-scanner-rbac.yaml`](k8s/base/05-scanner-rbac.yaml)) und bewertet jeden Workload anhand von vier CIS-orientierten Regeln:

| Rule-ID | Severity | Prüfung |
| :--- | :--- | :--- |
| `CIS-K8S-01` | `HIGH` | Erzwingt `securityContext.runAsNonRoot: true` (Schutz vor Root-Ausführung) |
| `CIS-K8S-02` | `MEDIUM` | Prüft auf unveränderliches Root-Dateisystem (`readOnlyRootFilesystem: true`) |
| `CIS-K8S-03` | `MEDIUM` | Prüft explizite CPU- und Memory-`requests` sowie `limits` (Noisy-Neighbor-Schutz) |
| `CIS-K8S-04` | `HIGH` | Prüft unveränderliche Image-Tags (kein `:latest`) sowie HTTP-Erreichbarkeit & Security-Header per Resilience4j-Probe |

### Security by Design (Plattform-Härtung)
* **Least-Privilege RBAC:** `compliance-scanner-sa` darf ausschließlich lesend auf `target-zone` zugreifen (`list pods` -> `yes`, `delete pods` -> `no`, `list secrets` -> `no`, `kube-system` -> `no`).
* **Minimale Angriffsfläche:** `audit-api` läuft mit `automountServiceAccountToken: false` (kein Zugriff auf die Kubernetes-API).
* **Gehärtete Container:** Multi-Stage-Docker-Builds (`maven:3.9.9-eclipse-temurin-21` -> `eclipse-temurin:21-jre-alpine`), Non-Root (`1001:1001`), `readOnlyRootFilesystem: true` und `allowPrivilegeEscalation: false`.

---

## Tech Stack

| Schicht | Technologien |
| :--- | :--- |
| **Microservices** | Java 21 LTS, Spring Boot 3.3.5, Spring Data JPA, Spring AMQP, Spring Data Redis |
| **Schnittstellen & Verträge** | REST/JSON, OpenAPI 3.0 (Swagger UI), RFC 9457 Problem Details, gRPC 1.64 / Protobuf 3.25 |
| **Resilienz & Observability** | Resilience4j (Retry + Circuit Breaker), Spring Boot Actuator, Micrometer / Prometheus |
| **Backing Services** | PostgreSQL (`audit-db`, `findings-db`), Redis, RabbitMQ |
| **Infrastruktur & Build** | Kubernetes (`kind`), Terraform (IaC), Docker Multi-Stage, Fabric8 Kubernetes Client |

---

## Quickstart (Lokaler `kind`-Cluster)

### Voraussetzungen
* Docker Desktop, `kind`, `kubectl` und Terraform (`>= 1.5`)
* Kein lokales Maven erforderlich (Kompilierung & Protobuf-Codegen laufen reproduzierbar im Multi-Stage-Dockerfile)

### 1. Zielumgebung (`target-zone`) via Terraform provisionieren
```powershell
kind create cluster --name compliance-dev
terraform -chdir=iac init
terraform -chdir=iac apply -auto-approve
```

### 2. Backing Services & RBAC (`compliance-system`) ausrollen
```powershell
kubectl apply -f k8s\base\
kubectl get pods,svc -n compliance-system
```

### 3. Microservices bauen, in `kind` laden & deployen
```powershell
docker build -f services\compliance-scanner\Dockerfile -t compliance-scanner:1.0.0 .
docker build -f services\audit-api\Dockerfile -t audit-api:1.0.0 .

kind load docker-image compliance-scanner:1.0.0 --name compliance-dev
kind load docker-image audit-api:1.0.0 --name compliance-dev

kubectl apply -f k8s\apps\
kubectl get pods,svc -n compliance-system
```

### 4. API lokal erreichbar machen
```powershell
kubectl port-forward -n compliance-system svc/audit-api 8080:8080
```
* **Swagger UI:** `http://localhost:8080/swagger-ui.html`
* **Prometheus-Metriken:** `http://localhost:8080/actuator/prometheus`

---

## API-Endpunkte (`audit-api`)

| Methode | Pfad | Beschreibung |
| :--- | :--- | :--- |
| `POST` | `/v1/audits` | Startet asynchronen Audit (`202 Accepted` + `Location`-Header; unterstützt `Idempotency-Key` via Redis) |
| `GET` | `/v1/audits/{auditId}` | Liefert Status & Detail-Findings via gRPC (automatischer Redis-Stale-Fallback bei Scanner-Ausfall) |
| `GET` | `/v1/audits` | Listet die 25 zuletzt gestarteten Audits |

Fehlerantworten folgen standardisiert **RFC 9457 (`application/problem+json`)**.

---

## Verifizierte End-to-End- & Chaos-Tests

Vollständig reproduzierbar über das Demo-Skript [scripts/demo-e2e.ps1](scripts/demo-e2e.ps1) (Vortrags- & Q&A-Leitfaden: [docs/presentation-guide.md](docs/presentation-guide.md)).

Alle Kern- und Resilienzszenarien wurden live im `kind`-Cluster verifiziert:

| Testszenario | Nachgewiesenes Ergebnis |
| :--- | :--- |
| **RBAC Least-Privilege** | `kubectl auth can-i`: `list pods` in `target-zone` = `yes`; `delete pods`, `list secrets` und `kube-system` = `no` |
| **Idempotenz (`POST /v1/audits`)** | Wiederholter Request mit identischem `Idempotency-Key` liefert dieselbe `auditId` mit `idempotentReplay: true` |
| **E2E-Scan (`target-zone`)** | `status: COMPLETED`, `dataSource: LIVE_GRPC`, `complianceScore: 67` (`8/12` Checks bestanden: `compliant-app` 4/4 PASS, `flaky-target` 4/4 PASS, `non-compliant-app` 4/4 FAIL) |
| **HTTP-Resilienz (`flaky-target`)** | Nachgewiesene Retries bei HTTP `503` und `2000ms`-Timeout inkl. Resilience4j Circuit-Breaker-Übergang (`CLOSED` -> `OPEN`) |
| **Dead-Letter-Queue (`poison-pill`)** | Nach 3 fehlgeschlagenen Versuchen deterministisches `NACK(requeue=false)` in `audit.dlq` |
| **Graceful Degradation (`replicas=0`)** | Bei gestopptem `compliance-scanner` liefert `GET /v1/audits/{id}` weiterhin `200 OK` mit `degraded: true`, `dataSource: REDIS_STALE_CACHE` und `circuitBreakerState: OPEN` |
| **RFC 9457 Fehlerbehandlung** | Unbekannte `auditId` liefert HTTP `404` als `application/problem+json` |

---

## Repository-Struktur

```text
cloud-compliance-monitor/
├── docs/
│   ├── adr/                 # 5 Architecture Decision Records (ADR-0001 bis ADR-0005)
│   ├── architecture/        # Systemarchitektur, C4-Diagramme & SLOs
│   └── presentation-guide.md # 10-Minuten-Storyline, Demo-Checkliste & Q&A
├── iac/                     # Terraform IaC für Namespace target-zone & Test-Workloads
├── k8s/
│   ├── base/                # Namespace, PostgreSQL (2x), Redis, RabbitMQ, Scanner-RBAC
│   └── apps/                # Deployments & Services für compliance-scanner und audit-api
├── proto/
│   └── compliance.proto     # Gemeinsamer Schema-first gRPC/Protobuf-Vertrag
├── scripts/
│   └── demo-e2e.ps1         # Reproduzierbares E2E- & Chaos-Demo-Skript
└── services/
    ├── audit-api/           # Java 21 / Spring Boot 3 REST-Fassade & gRPC-Client
    └── compliance-scanner/  # Java 21 / Spring Boot 3 Worker, Rule Engine & gRPC-Server
```
