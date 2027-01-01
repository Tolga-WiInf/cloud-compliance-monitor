# ADR-0004: Resilienz- & Graceful-Degradation-Strategie (Resilience4j + Redis)

* **Status:** Accepted
* **Datum:** 2027-01-01

## Kontext
In verteilten Cloud-Systemen sind Ausfälle einzelner Services oder instabile Zielsysteme (*Flaky Targets*) der Normalfall (*Design for Failure*). Sowohl doppelte Client-Requests (Netzwerk-Retries) als auch ein Ausfall des `compliance-scanner` dürfen weder doppelte Scans auslösen noch den Lesezugriff vollständig lahmlegen.

## Entscheidung
Wir implementieren ein mehrstufiges Resilienzkonzept mit **Resilience4j** und **Redis**:
1. **Idempotenz (`POST /v1/audits`):** Der `Idempotency-Key`-Header wird mit 24-Stunden-TTL in Redis gespeichert, sodass wiederholte Requests deterministisch dieselbe `auditId` liefern.
2. **Schutz gegen Flaky Targets (`compliance-scanner`):** Striktes HTTP-Timeout (2 s), begrenzte Retries mit **Exponential Backoff + Jitter** und Circuit Breaker verhindern Thread-Blockaden und *Retry Storms*.
3. **Graceful Degradation (`GET /v1/audits/{id}`):** Erfolgreiche Finding-Antworten werden als Snapshot in Redis gecacht. Fällt `compliance-scanner` aus und öffnet der gRPC-Circuit-Breaker in `audit-api`, liefert die API automatisch die letzten bekannten Ergebnisse aus Redis mit dem Flag `"degraded": true` (SLO: `p95 < 50 ms`) statt HTTP `500`.

## Verworfene Alternativen
* **Fail-Fast ohne Fallback (HTTP 503):** Technisch einfacher, führt aber bei kurzzeitigem Scanner-Restart sofort zu komplett unbrauchbaren Audit-Abfragen.
* **Daten-Replikation über Event-Carry-State in `audit_db`:** Erhöht die Daten-Duplikation und koppelt das Schema von `audit_db` unnötig an die Finding-Struktur.

## Konsequenzen & Trade-offs
* **Positiv:** Hohe Fehlertoleranz im Live-Chaos-Test (Pod-Kill des Scanners), Schutz vor Doppel-Ausführungen und transparente Kennzeichnung veralteter Daten (`degraded: true`).
* **Negativ:** Temporär veraltete Leseansichten (*Stale Reads*) während eines Scanner-Ausfalls; zusätzlicher Abstimmungsbedarf bei Timeouts und Circuit-Breaker-Schwellenwerten.
