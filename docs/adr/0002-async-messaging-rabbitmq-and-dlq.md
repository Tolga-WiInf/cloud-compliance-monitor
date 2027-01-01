# ADR-0002: Asynchrone Entkopplung via RabbitMQ & Dead-Letter-Queue (DLQ)

* **Status:** Accepted
* **Datum:** 2027-01-01

## Kontext
Compliance-Scans umfassen Abfragen gegen die Kubernetes-API sowie aktive HTTP-Probes gegen Ziel-Workloads (inkl. langsamer oder instabiler *Flaky Targets*). Eine synchrone Ausführung im HTTP-Request würde zu hohen Latenzen, Thread-Pool-Erschöpfung und Timeout-Kaskaden führen und das Write-SLO (`p95 < 150 ms`) verletzen.

## Entscheidung
Audit-Aufträge werden vollständig asynchron über **RabbitMQ (AMQP 0-9-1)** entkoppelt:
* `audit-api` persistiert den Auftrag als `PENDING`, publiziert ein `AuditRequested`-Event an die persistente Queue `audit.requests` und antwortet sofort mit **`202 Accepted`** (inkl. `Location`-Header).
* `compliance-scanner` konsumiert im *Competing-Consumers*-Muster mit **Manual Acknowledgement** (`ack`/`nack`). Nach Abschluss publiziert er `AuditCompleted` auf `audit.results`.
* Nicht verarbeitbare Nachrichten (*Poison Pills*) werden nach maximal **3 Retry-Versuchen** automatisch über eine Dead-Letter-Exchange in **`audit.dlq`** geroutet, statt die Queue dauerhaft zu blockieren.

## Verworfene Alternativen
* **Synchrone HTTP/gRPC-Scan-Ausführung:** Einfachere Implementierung, aber direkte Kopplung an Scan-Laufzeiten und sofortige Fehlerfortpflanzung bei Lastspitzen.
* **Apache Kafka:** Hervorragend für High-Throughput Event-Streaming und Replay, aber deutlich höherer RAM- und Betriebs-Overhead im lokalen `kind`-Cluster ohne Bedarf an Log-Compaction.

## Konsequenzen & Trade-offs
* **Positiv:** Stabile API-Latenzen unabhängig von Scan-Dauer, Lastglättung (*Load Leveling*) bei CI/CD-Bursts, `0 %` stiller Job-Verlust durch persistente Queues und DLQ.
* **Negativ:** Zusätzliche Infrastrukturkomponente im Cluster; Clients müssen Ergebnisse pollen (`GET /v1/audits/{id}`) statt sie direkt in der `POST`-Antwort zu erhalten.
