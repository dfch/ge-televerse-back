---
classification: null
created: '2026-12-10T09:03:38.218+01:00'
id: 3bdaf8ca-c7ca-42e4-9b61-f456524a989d
status: accepted
type: dec
updated: '2026-12-10T09:37:31.562+01:00'
version: 1.0.0
---

# Adopt principle PR14: stability patterns

## Context and Problem Statement

The backend runs several pods behind a load balancer and depends on Hazelcast, S3, an antivirus engine and Ghostscript processes. A slow or failing dependency, or a burst of uploads, must not exhaust the memory, the threads or the connections of a pod. The architecture needs a stated rule (principle library entry PR14 of TXT d08f245d, after Release It!).

## Decision Drivers

- Uploads up to 50 MB are buffered in memory and converted with CPU-heavy libraries.
- Dependencies over the network can hang.
- Peak load (the README names a breakdown at about 4000 simultaneous users before the thumbnail cache).

## Considered Options

Stability patterns at every boundary (timeouts, bulkheads, bounded queues, graceful degradation); rely on platform autoscaling alone; no explicit limits.

## Decision Outcome

Adopt PR14, stability patterns, for every call that can block or grow: bounded waits (antivirus connect and scan timeouts, `tryLock` with wait and lease, Ghostscript kill after 15 s, S3 timeouts), bulkheads per pod for upload, edit, merge and finalize (`429` with `Retry-After` when full), bounded schedulers and queues (gs-worker), and graceful degradation where a result can be rebuilt (thumbnail cache miss, PDFBox when gs is missing). Scope: general.

### Consequences

- Each limit is a configuration value under `app.*` and has to be sized against the pod's memory.
- A full bulkhead refuses work instead of queueing it without bound.

### Confirmation

Test: `SchedulingPoolTest`, `MultipartLimitsTest`, the admission and timeout tests of the controllers and `AntivirusServiceTest` (scan timeout) pass; the metrics `resilience4j_bulkhead_available_concurrent_calls`, `televerse_gs_queue_depth` and `televerse_av_scan_duration` show the limits in operation.

## Roles and Responsibilities

### Accountable

Maintainers of ge-televerse-back, République et canton de Genève (upstream)

### Responsible

- Developers of the backend

### Support

### Consulted

- Operations of the platform

### Informed

## Tags

- arch.principle
- general
- origin.inferred

## Source

Principle library of TXT d08f245d-03d4-4376-9cbd-b00d0dd93ed8, entry PR14. Evidence: `config/AdmissionConfig.java`, `application.yml` (`app.admission`, `app.session-lock`, `app.ghostscript`, `app.antivirus`, `spring.cloud.aws.http`), `service/GhostscriptService.java`, `service/ThumbnailCacheService.java`.

## More Information

Adopted from the code: recorded on 2026-12-10 from the existing implementation of ge-televerse-back, and accepted because that implementation is the decision of its maintainers (République et canton de Genève).

## Updates

<!-- Newest entry first -- prepend new entries directly below this comment. -->

### 2026-12-10 08:37:00.000Z - Accepted

Accepted by the fork owner: the decision is adopted from the code of the upstream maintainers.

### 2026-12-10 08:03:00.000Z - Created

Recorded from the existing design for the architecture model of FEAT feat-1-icap-antivirus.
