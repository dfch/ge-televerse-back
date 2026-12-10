---
classification: null
created: '2026-12-10T09:03:38.317+01:00'
id: 6d809cf0-6092-4fc9-b836-93ee2eaccb55
status: accepted
type: dec
updated: '2026-12-10T09:37:31.653+01:00'
version: 1.0.0
---

# Adopt principle PR16: observability

## Context and Problem Statement

The backend runs as several pods on a platform operated by another team. Operators must see whether each pod and each dependency works, and why it does not, without access to the code. The architecture needs a stated rule (principle library entry PR16 of TXT d08f245d).

## Decision Drivers

- Dependencies whose failure stops uploads (antivirus with fail-mode closed, Hazelcast, S3).
- Limits that must be sized in operation (bulkheads, Ghostscript workers, S3 connection pool).
- Management endpoints must not be reachable from the internet.

## Considered Options

Metrics, health groups and structured logs on a separate management port; logs only; metrics on the business port.

## Decision Outcome

Adopt PR16, observability: each dependency and each limit exposes a metric or a health state, on the management port 9000 only (`/actuator/health/liveness`, `/actuator/health/readiness`, `/actuator/prometheus`). Business meters are named `televerse.*` (antivirus availability, scan durations, Ghostscript, thumbnail cache, originator rejections, preview errors). Values received from external servers are cleaned before they are logged. Scope: general.

### Consequences

- Alert rules (for example `televerse_av_available` at 0 for more than 1 minute) live in the platform's monitoring, not in this repository.
- Meter names and labels are a contract: FEAT feat-1 keeps them unchanged (ACC-013).

### Confirmation

Test: the `/actuator/prometheus` output of a running pod contains the `televerse_*` meters named in README section Deployment; `AntivirusServiceTest` asserts the `televerse.av.*` meters and the gauge.

## Roles and Responsibilities

### Accountable

Maintainers of ge-televerse-back, République et canton de Genève (upstream)

### Responsible

- Developers of the backend

### Support

- Operations of the platform

### Consulted

### Informed

## Tags

- arch.principle
- general
- origin.inferred

## Source

Principle library of TXT d08f245d-03d4-4376-9cbd-b00d0dd93ed8, entry PR16. Evidence: `application.yml` (`management.*`), `config/MetricsConfiguration.java`, README section Deployment.

## More Information

Adopted from the code: recorded on 2026-12-10 from the existing implementation of ge-televerse-back, and accepted because that implementation is the decision of its maintainers (République et canton de Genève).

## Updates

<!-- Newest entry first -- prepend new entries directly below this comment. -->

### 2026-12-10 08:37:00.000Z - Accepted

Accepted by the fork owner: the decision is adopted from the code of the upstream maintainers.

### 2026-12-10 08:03:00.000Z - Created

Recorded from the existing design for the architecture model of FEAT feat-1-icap-antivirus.
