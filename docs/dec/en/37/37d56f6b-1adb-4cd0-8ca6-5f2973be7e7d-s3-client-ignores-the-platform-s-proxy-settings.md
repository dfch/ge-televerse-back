---
classification: null
created: '2026-12-10T09:04:40.499+01:00'
id: 37d56f6b-1adb-4cd0-8ca6-5f2973be7e7d
status: accepted
type: dec
updated: '2026-12-10T09:37:32.362+01:00'
version: 1.0.0
---

# S3 client ignores the platform's proxy settings

## Context and Problem Statement

The S3 endpoint is on-premises. The platform sets an egress proxy through system properties and environment variables; the Netty S3 client used them and every upload timed out (`Acquire operation took longer than 10000 milliseconds`) after the Spring Boot 4 migration.

## Decision Drivers

- Reliable access to the on-premises S3 endpoint.
- No dependency on the egress proxy for internal traffic.

## Considered Options

Force `useSystemPropertyValues(false)` and `useEnvironmentVariableValues(false)` on the client's proxy configuration; add the S3 host to the proxy's exclusion list; route through the proxy.

## Decision Outcome

`S3Configuration` builds the Netty S3 client with proxy settings from system properties and environment variables turned off. This is deliberate, and it must not be "fixed" (README S3 note in section Deployment, comment in `S3Configuration`).

### Consequences

- An S3 endpoint outside the State network would need its own proxy configuration.
- The connection pool is monitored with the `aws_sdk_http_*` meters.

### Confirmation

Test: uploads in an environment with the platform's proxy variables set reach S3 without acquisition timeouts; `S3Configuration` keeps the two settings.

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

`config/S3Configuration.java`; README S3 note in section Deployment.

## Related Artifacts

### Decisions

- DEC 3bdaf8ca-c7ca-42e4-9b61-f456524a989d: Adopt principle PR14: stability patterns

## More Information

Adopted from the code: recorded on 2026-12-10 from the existing implementation of ge-televerse-back, and accepted because that implementation is the decision of its maintainers (République et canton de Genève).

## Updates

<!-- Newest entry first -- prepend new entries directly below this comment. -->

### 2026-12-10 08:37:00.000Z - Accepted

Accepted by the fork owner: the decision is adopted from the code of the upstream maintainers.

### 2026-12-10 08:03:00.000Z - Created

Recorded from the existing design for the architecture model of FEAT feat-1-icap-antivirus.
