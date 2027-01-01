# Architecture Decision Records (ADRs)

Dieses Verzeichnis dokumentiert alle wesentlichen Architekturentscheidungen des **Automated Cloud Compliance & Risk Monitor** inklusive verworfener Alternativen und bewusster Trade-offs.

| ID | Entscheidung | Status | Datum |
| :--- | :--- | :--- | :--- |
| [ADR-0001](0001-microservice-decomposition-and-database-per-service.md) | 2-Microservice-Schnitt & Database-per-Service | Accepted | 2027-01-01 |
| [ADR-0002](0002-async-messaging-rabbitmq-and-dlq.md) | Asynchrone Entkopplung via RabbitMQ & Dead-Letter-Queue | Accepted | 2027-01-01 |
| [ADR-0003](0003-polyglot-communication-rest-vs-grpc.md) | Extern REST/JSON (RFC 9457) vs. Intern gRPC/Protobuf | Accepted | 2027-01-01 |
| [ADR-0004](0004-resilience-and-graceful-degradation.md) | Resilience4j, Idempotency-Key & Redis Stale-Read-Fallback | Accepted | 2027-01-01 |
| [ADR-0005](0005-cloud-neutral-iac-and-security-by-design.md) | Cloud-neutrale Open-Source-Architektur, Terraform IaC & Read-Only RBAC | Accepted | 2027-01-01 |
