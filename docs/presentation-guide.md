# Präsentations- & Q&A-Leitfaden: Cloud Compliance Monitor

Kompakter Leitfaden für Vortrag, Live-Demo und technische Rückfragen (Prüfung & Portfolio-Review).

---

## 1. Storyline (10-Minuten-Vortrag)

| Zeit | Abschnitt | Kernaussage |
| :--- | :--- | :--- |
| **0:00 – 1:30** | **Problem & Zielbild** | Manuelle Cluster-Audits sind fehleranfällig und skalieren nicht. Ziel: Automatisierte, Cloud-neutrale Compliance-Prüfung (CIS-K8S) mit strikter Trennung zwischen Kontroll- (`compliance-system`) und Zielumgebung (`target-zone`). |
| **1:30 – 3:30** | **Architektur & ADRs** | Kurz durch das Mermaid-Diagramm im `README.md` führen: `audit-api` (REST, 2 Replicas) ↔ RabbitMQ (asynchron, Manual ACK, DLQ) ↔ `compliance-scanner` (Rule Engine, gRPC-Server) ↔ `target-zone` (Terraform IaC). |
| **3:30 – 7:00** | **Live-Demo (`demo-e2e.ps1`)** | Skript laufen lassen und live kommentieren: RBAC-Isolation, Redis-Idempotenz, Live-gRPC-Scan (`67 %` Score, 8/12 PASS), RFC 9457 (`404`), Poison-Pill → `audit.dlq` und Scanner-Ausfall (`replicas=0`) → Redis-Stale-Read-Fallback (`degraded: true`). |
| **7:00 – 8:30** | **Security & Resilienz** | Least-Privilege RBAC (`compliance-scanner-sa`), `automountServiceAccountToken: false` bei `audit-api`, Non-Root (`1001:1001`), Read-Only Root-FS, Resilience4j (Retry + Circuit Breaker). |
| **8:30 – 10:00** | **Fazit & Production Roadmap** | Alle SLOs und Chaos-Szenarien lokal verifiziert; Ausblick auf produktive Härtung (mTLS/NetworkPolicies, External Secrets, OpenTelemetry, CI/CD). |

---

## 2. Live-Demo-Kochrezept

### Vorbereitung (5 Minuten vor dem Start)
1. Docker Desktop und `kind`-Cluster (`compliance-dev`) prüfen: `kubectl get pods -n compliance-system` (alle Pods `Running`, `1/1`).
2. **Terminal 1** für Port-Forward starten und offen lassen.
3. Browser-Tab mit `http://localhost:8080/swagger-ui.html` (und optional GitHub-`README.md`) öffnen.
4. **Terminal 2** im Repo-Root bereitstellen.

```powershell
# Terminal 1 (Port-Forward offen lassen)
kubectl port-forward -n compliance-system svc/audit-api 8080:8080

# Terminal 2 (Vollständige Live-Demo inkl. Chaos-Tests)
powershell -ExecutionPolicy Bypass -File .\scripts\demo-e2e.ps1

# Alternative bei knapper Zeit (nur Happy Path, ohne Chaos-Tests)
powershell -ExecutionPolicy Bypass -File .\scripts\demo-e2e.ps1 -SkipChaos
```

### Notfall-Fallback (Plan B, falls der Cluster hakt)
* **Port-Forward abgebrochen:** In Terminal 1 mit `Strg + C` stoppen und `kubectl port-forward` neu starten.
* **Scanner noch auf 0 Replicas:** Mit einem Befehl sofort wiederherstellen:

```powershell
kubectl scale deployment/compliance-scanner -n compliance-system --replicas=1
kubectl rollout status deployment/compliance-scanner -n compliance-system --timeout=120s
```

* **Docker/Cluster komplett blockiert:** Auf die dokumentierten Ergebnisse im `README.md`, die 5 ADRs (`docs/adr/`) und `proto/compliance.proto` wechseln und die Architektur-Entscheidungen am Code erläutern.

---

## 3. Q&A-Spickzettel (Typische Prüfer- & Recruiter-Fragen)

### Q1: Warum Microservices und Database-per-Service statt eines Monolithen? (ADR-0001)
* **Antwort:** `audit-api` (hohe Verfügbarkeit, schnelle HTTP-Antworten, horizontal skalierbar auf 2+ Replicas) und `compliance-scanner` (I/O-intensive K8s-API- & HTTP-Probes, privilegierter Read-Only-Zugriff auf `target-zone`) haben völlig unterschiedliche Sicherheits- und Skalierungsprofile.
* **Trade-off:** Höhere Betriebs- und Datenkonsistenz-Komplexität (Eventual Consistency) bewusst in Kauf genommen, dafür strikte Sicherheitsisolation (`audit-api` hat gar keinen K8s-API-Token) und unabhängige Deployments.

### Q2: Warum RabbitMQ statt Apache Kafka? (ADR-0002)
* **Antwort:** Der Anwendungsfall ist klassisches **Task-Queueing / Work-Distribution** mit überschaubarem Nachrichtenvolumen, manuellem ACK (`prefetchCount=1`) und nativem Dead-Letter-Routing (`audit.dlq`) für Gift-Nachrichten.
* **Trade-off:** Kafka wäre für Event-Sourcing oder Millionen Events/Sekunde überlegen, bringt aber deutlich höheren Betriebs- und Ressourcen-Overhead für einen lokalen/schlanken Cluster.

### Q3: Warum REST/JSON extern und gRPC/Protobuf intern? (ADR-0003)
* **Antwort:** Extern profitieren Clients, Browser und Swagger UI von standardisiertem REST/JSON inkl. **RFC 9457 Problem Details**. Intern zwischen `audit-api` und `compliance-scanner` liefert Schema-first gRPC (`proto/compliance.proto`) strikte Typensicherheit, binäre Serialisierung über HTTP/2 und automatische Code-Generierung als gemeinsamen Vertrag.

### Q4: Wie gehen Sie mit Ausfällen um? (CAP-Theorem & ADR-0004)
* **Antwort:** Bei einem Ausfall des `compliance-scanner` priorisiert der Lese-Pfad **Verfügbarkeit vor strikter Aktualität (AP statt CP)**: Der Resilience4j Circuit Breaker öffnet (`OPEN`) und `audit-api` liefert automatisch den letzten bekannten Snapshot aus Redis (`degraded: true`, `dataSource: REDIS_STALE_CACHE`).
* **Transparenz:** Der Client wird nicht getäuscht — die Antwort kennzeichnet den degradierten Zustand explizit über `degraded`, `dataSource`, `circuitBreakerState` und `degradedReason`.

### Q5: Wie stellen Sie sicher, dass doppelte Requests keine doppelten Scans auslösen?
* **Antwort:** Über den HTTP-Header `Idempotency-Key` bei `POST /v1/audits`. `audit-api` prüft und speichert den Key atomar in Redis; ein wiederholter Aufruf liefert dieselbe `auditId` mit `idempotentReplay: true` zurück, ohne eine neue RabbitMQ-Nachricht zu erzeugen.

### Q6: Warum Terraform und `kind` statt AWS/Azure/GCP Managed Services? (ADR-0005)
* **Antwort:** Bewusste **Cloud-Neutralität (kein Vendor Lock-in)** und volle lokale Reproduzierbarkeit zum Nulltarif. Die `target-zone` wird deklarativ per Terraform-Modul (`iac/modules/target-app`) provisioniert und lässt sich identisch auf EKS, AKS oder GKE ausrollen.

### Q7: Wie ist Security by Design konkret umgesetzt?
* **Least-Privilege RBAC:** `compliance-scanner-sa` darf ausschließlich lesend auf `target-zone` zugreifen (live nachgewiesen über `kubectl auth can-i`: `list pods` = `yes`, `delete pods` / `list secrets` / `kube-system` = `no`).
* **Container-Härtung:** Multi-Stage-Builds auf Alpine-JRE-Basis, Non-Root (`UID/GID 1001`), `readOnlyRootFilesystem: true`, `allowPrivilegeEscalation: false` und `automountServiceAccountToken: false` bei `audit-api`.

### Q8: Was fehlt noch für den echten Produktionsbetrieb? (Production Readiness)
* **Netzwerk & Kryptografie:** Kubernetes `NetworkPolicies` (Default-Deny) und mTLS (z. B. via Istio/Linkerd) zwischen den Services.
* **Secrets & Config:** Auslagerung von Passwörtern aus K8s-Manifesten in einen Secret-Store (HashiCorp Vault / External Secrets Operator).
* **Observability & CI/CD:** Distributed Tracing mit OpenTelemetry (Korrelation über `auditId` / Trace-ID) sowie automatisierte GitHub-Actions-Pipeline (Build, Unit-/Integrationstests, Trivy-Image-Scan).

---

## 4. Kennzahlen auf einen Blick

* **Architektur:** 2 Java-21/Spring-Boot-3-Microservices, 5 ADRs, 1 gemeinsamer Protobuf-Vertrag (`proto/compliance.proto`).
* **Rule Engine:** 4 CIS-K8S-Regeln (`CIS-K8S-01` bis `04`) × 3 Target-Workloads = **12 Checks** (`compliant-app` 4/4 PASS, `flaky-target` 4/4 PASS, `non-compliant-app` 4/4 FAIL → **67 % Compliance-Score**).
* **Resilienz:** 3 Retries vor `NACK(requeue=false)` in `audit.dlq`; Circuit Breaker (`CLOSED` → `OPEN` → `HALF_OPEN`) mit Redis-Stale-Read-Fallback.
