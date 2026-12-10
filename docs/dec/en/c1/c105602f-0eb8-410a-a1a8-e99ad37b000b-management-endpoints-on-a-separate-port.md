---
classification: null
created: '2026-12-10T09:04:40.432+01:00'
id: c105602f-0eb8-410a-a1a8-e99ad37b000b
status: accepted
type: dec
updated: '2026-12-10T09:37:32.300+01:00'
version: 1.0.0
---

# Management endpoints on a separate port

## Context and Problem Statement

Health, info and Prometheus endpoints are needed by the kubelet probes and by the platform's monitoring. They must not be reachable from the internet.

## Decision Drivers

- Exposure of management interfaces (Security perspective).
- Probes and scraping from inside the cluster.

## Considered Options

A separate management port; the business port with path filtering at the edge; no management endpoints.

## Decision Outcome

Spring Boot Actuator runs on port 9000 (`management.server.port`), separate from the business port 8080. Only `health`, `info` and `prometheus` are exposed. Liveness and readiness are separate health groups. The edge routes only the business port.

### Consequences

- The platform's network configuration must not route port 9000 from outside the cluster.

### Confirmation

Test: a running pod answers `/actuator/health/liveness` on 9000 and not on 8080.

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

- arch.decision
- origin.inferred

## Source

`application.yml` (`management.*`); README section Deployment.

## Related Artifacts

### Decisions

- DEC 6d809cf0-6092-4fc9-b836-93ee2eaccb55: Adopt principle PR16: observability
- DEC e25db15e-85d1-46f3-903a-192fcbc848fc: Adopt principle PR06: defence in depth

## More Information

Adopted from the code: recorded on 2026-12-10 from the existing implementation of ge-televerse-back, and accepted because that implementation is the decision of its maintainers (République et canton de Genève).

## Updates

<!-- Newest entry first -- prepend new entries directly below this comment. -->

### 2026-12-10 08:37:00.000Z - Accepted

Accepted by the fork owner: the decision is adopted from the code of the upstream maintainers.

### 2026-12-10 08:03:00.000Z - Created

Recorded from the existing design for the architecture model of FEAT feat-1-icap-antivirus.
