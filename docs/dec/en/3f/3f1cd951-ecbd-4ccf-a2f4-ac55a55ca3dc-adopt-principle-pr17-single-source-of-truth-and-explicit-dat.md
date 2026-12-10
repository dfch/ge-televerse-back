---
classification: null
created: '2026-12-10T09:03:38.402+01:00'
id: 3f1cd951-ecbd-4ccf-a2f4-ac55a55ca3dc
status: accepted
type: dec
updated: '2026-12-10T09:37:31.721+01:00'
version: 1.0.0
---

# Adopt principle PR17: single source of truth and explicit data ownership

## Context and Problem Statement

A session is created on one pod, receives uploads on any other pod, and is read by a third. The local disk of a pod is not visible to the others. Each piece of state therefore needs one owner that every pod reads. The architecture needs a stated rule (principle library entry PR17 of TXT d08f245d).

## Decision Drivers

- Load balancing without session affinity.
- Session state that must survive a change of pod and expire on its own.
- Large binary content that does not belong in an in-memory grid.

## Considered Options

One owner per class of data (Hazelcast for session state, S3 for documents, caches marked as caches); sticky sessions with local state; a relational database for everything.

## Decision Outcome

Adopt PR17, single source of truth: session state lives only in the Hazelcast map `televerse-sessions`, the one-session-per-IP binding only in `televerse-originators`, the page PDFs and the final PDF only on S3. The thumbnail map is a cache, never a source: a miss rebuilds the thumbnail from the page PDF. No pod keeps state that another pod needs. Scope: general (Information view).

### Consequences

- Hazelcast and S3 are availability dependencies of every request that touches a session.
- Expired sessions must clean their S3 objects (expiry listener with a purge claim, so one pod purges).

### Confirmation

Test: a page uploaded through one pod is visible through another (the multi-pod design of README section Multi-pod distribution); `ThumbnailCacheService` tests show that a cache miss regenerates and never fails the request.

## Roles and Responsibilities

### Accountable

Maintainers of ge-televerse-back, République et canton de Genève (upstream)

### Responsible

- Developers of the backend

### Support

### Consulted

### Informed

## Tags

- arch.principle
- general
- origin.inferred

## Source

Principle library of TXT d08f245d-03d4-4376-9cbd-b00d0dd93ed8, entry PR17. Evidence: README section Multi-pod distribution, `service/SessionService.java`, `service/ThumbnailCacheService.java`, `service/StorageService.java`.

## More Information

Adopted from the code: recorded on 2026-12-10 from the existing implementation of ge-televerse-back, and accepted because that implementation is the decision of its maintainers (République et canton de Genève).

## Updates

<!-- Newest entry first -- prepend new entries directly below this comment. -->

### 2026-12-10 08:37:00.000Z - Accepted

Accepted by the fork owner: the decision is adopted from the code of the upstream maintainers.

### 2026-12-10 08:03:00.000Z - Created

Recorded from the existing design for the architecture model of FEAT feat-1-icap-antivirus.
