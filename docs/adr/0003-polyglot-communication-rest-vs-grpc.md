# ADR-0003: Polyglotte Kommunikation - Extern REST/JSON (RFC 9457) vs. Intern gRPC/Protobuf

* **Status:** Accepted
* **Datum:** 2027-01-01

## Kontext
Externe Nutzer (IT-Auditoren, CI/CD-Pipelines, Browser/Swagger) benötigen eine leicht zugängliche, selbstbeschreibende Schnittstelle. Für den internen synchronen Lesezugriff von `audit-api` auf Detail-Findings im `compliance-scanner` stehen hingegen Typsicherheit, geringe Serialisierungskosten und strikte Vertragstreue im Vordergrund.

## Entscheidung
Es wird bewusst eine **polyglotte Kommunikationsstrategie** umgesetzt:
* **Nord-Süd (Extern):** REST über HTTP/JSON mit OpenAPI 3.0 Dokumentation und standardisierten Fehlerantworten nach **RFC 9457** (`application/problem+json`).
* **Ost-West (Intern, synchroner Read):** **gRPC über HTTP/2** mit Schema-first-Vertrag in `proto/compliance.proto` (Protobuf v3) auf Port `9090`.

## Verworfene Alternativen
* **Durchgehend REST/JSON:** Einheitlicher Stack, jedoch größere Payloads, schwächere Compile-Time-Vertragsprüfung und höhere Serialisierungslatenz bei großen Finding-Listen.
* **Durchgehend gRPC (inkl. extern):** Erfordert gRPC-Web oder einen Transcoding-Proxy (z. B. Envoy) für Standard-HTTP-Clients und erschwert Ad-hoc-Audits mit `curl`.

## Konsequenzen & Trade-offs
* **Positiv:** Optimale Developer Experience nach außen (REST + Swagger + RFC 9457) kombiniert mit striktem, binärem High-Performance-Vertrag zwischen den Microservices.
* **Negativ:** Zusätzlicher Build-Schritt (`protobuf-maven-plugin`) für die Code-Generierung aus `proto/compliance.proto` sowie zwei Protokolle im Monitoring/Debugging.
