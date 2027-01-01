# ADR-0005: Cloud-neutrale Open-Source-Architektur, Terraform IaC & Security by Design

* **Status:** Accepted
* **Datum:** 2027-01-01

## Kontext
Im IT-Risk- und Audit-Umfeld regulierter Branchen (z. B. Banken/KRITIS/DORA) sind Portabilität, Vermeidung von Vendor Lock-in sowie strikte Rechtebegrenzung (*Least Privilege*) zentrale Prüfkriterien. Zudem muss das Projekt reproduzierbar, kostenfrei und lokal vollständig demonstrierbar sein.

## Entscheidung
* **100 % Open-Source & Cloud-neutral:** Die Plattform läuft auf standardisiertem Kubernetes (lokal via `kind`) mit PostgreSQL, RabbitMQ und Redis statt proprietärer Hyperscaler-Dienste (kein AWS Config / SQS / DynamoDB).
* **Infrastructure as Code (IaC):** Test-Workloads im Namespace `target-zone` (Compliant, Non-Compliant und Flaky Target) werden über ein wiederverwendbares **Terraform-Modul** (`iac/modules/target-app`) reproduzierbar provisioniert.
* **Security & 12-Factor by Design:** Konfiguration strikt über Umgebungsvariablen (K8s ConfigMaps/Secrets), Multi-Stage-Container-Builds mit Non-Root-User, Container-Image-Scans via **Trivy** sowie ein dedizierter Kubernetes-ServiceAccount für den Scanner mit minimalen **Read-Only-RBAC-Rechten** (`get`, `list` auf `pods`, `deployments` und `services` ausschließlich in `target-zone`).

## Verworfene Alternativen
* **Hyperscaler-native Services (AWS/Azure Managed Stack):** Schnelleres Setup für Einzelkomponenten, erzeugt jedoch starken Vendor Lock-in, laufende Cloud-Kosten und erschwert lokale Reproduzierbarkeit.
* **Cluster-Admin-Rechte für den Scanner:** Verletzt das Prinzip der minimalen Rechtevergabe und wäre im IT-Audit selbst ein kritisches Finding.

## Konsequenzen & Trade-offs
* **Positiv:** Vollständige Portabilität auf jeden CNCF-konformen Kubernetes-Cluster (EKS, AKS, GKE, On-Prem), null laufende Kosten, vorbildliches Sicherheitsprofil für Audit-Demonstrationen.
* **Negativ:** Selbstbetrieb von Backing Services (PostgreSQL, RabbitMQ, Redis) im Cluster erfordert eigenes Lifecycle- und Manifest-Management.
