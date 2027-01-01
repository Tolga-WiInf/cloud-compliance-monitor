# ADR-0001: 2-Microservice-Schnitt & Database-per-Service

* **Status:** Accepted
* **Datum:** 2027-01-01

## Kontext
Der Compliance Monitor muss Audit-Aufträge hochverfügbar annehmen, parallel Kubernetes-Workloads scannen und Ergebnisse revisionssicher ablegen. Gleichzeitig soll die Architektur als Solo-Projekt wartbar bleiben, klare Bounded Contexts besitzen und strikte Dateneigentümerschaft (Database-per-Service) demonstrieren.

## Entscheidung
Das System wird in genau **zwei fachlich getrennte Microservices** mit jeweils eigener PostgreSQL-Datenbank geschnitten:
1. **`audit-api`** (Owner von `audit_db`): Externe REST-Fassade, Auftragsannahme, Lebenszyklus-Status (`PENDING`, `COMPLETED`, `FAILED`), Idempotenz und Read-Aggregation.
2. **`compliance-scanner`** (Owner von `findings_db`): Asynchroner Worker, Regel-Engine (`CIS-K8S-01` bis `CIS-K8S-04`), K8s-API-/HTTP-Probes und gRPC-Read-Server für Detail-Findings.

Kein Service greift direkt auf die Datenbank des anderen zu; der Datenaustausch erfolgt ausschließlich über definierte Schnittstellen (AMQP-Events und gRPC).

## Verworfene Alternativen
* **Modularer Monolith mit gemeinsamer Datenbank:** Geringerer Betriebsaufwand, verfehlt jedoch das Architekturziel unabhängiger Skalierbarkeit (z. B. HPA nur für den Scanner) und isolierter Fehlerdomänen.
* **Feingranularer Schnitt (4+ Services: API, Orchestrator, Rule-Engine, Notifier, Reporter):** Unverhältnismäßiger Koordinations-, Netzwerk- und Deployment-Overhead (*Distributed Monolith*-Risiko) im Rahmen eines Solo-Projekts.

## Konsequenzen & Trade-offs
* **Positiv:** Unabhängige Skalierung (HPA auf `compliance-scanner`), klare Fehlerisolation (Scanner-Ausfall blockiert keine `POST /v1/audits`), lose Kopplung der Datenschemata.
* **Negativ:** Keine verteilten ACID-Transaktionen über beide Datenbanken; Eventual Consistency zwischen Audit-Status und Findings muss über Events und Caching bewusst gehandhabt werden.
