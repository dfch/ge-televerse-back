---
classification: null
created: '2026-12-10T09:04:39.950+01:00'
id: ce37533b-fe47-4dc5-b14b-cbbd912c3c48
status: accepted
type: dec
updated: '2026-12-10T09:37:31.993+01:00'
version: 1.0.0
---

# Stateless backend pods with shared state in Hazelcast

## Context and Problem Statement

The backend runs on several pods behind a load balancer without session affinity. The browser's SSE connection lives on one pod while the phone's upload can arrive on any other, and the local disk of a pod is not visible to the others. Session state, the per-IP lock, thumbnails and upload events must be shared across pods.

## Decision Drivers

- Horizontal scaling and pod restarts without losing sessions.
- No session affinity on the platform's load balancer.
- Cross-pod delivery of SSE events.
- No application classes on the cluster members.

## Considered Options

A Hazelcast cluster used as a client (IMap for state, ITopic for events); sticky sessions with local state; a relational database with polling for events.

## Decision Outcome

Pods keep no state that another pod needs. Session state is stored as `HazelcastJsonValue` in the IMap `televerse-sessions`, the one-session-per-IP binding in `televerse-originators`, thumbnails in the cache map `televerse-thumbnails`, and upload events are fanned out on the ITopic `televerse-uploads`; each pod pushes only to the SSE sinks it holds. Mutations of a session are serialized cluster-wide with `IMap.tryLock(token)` (wait 2 s, lease 30 s); the lock is thread-affine, so the critical section runs on one `boundedElastic` thread. Production uses a Hazelcast client (pinned 5.4.0) against a cluster in a dedicated namespace; dev uses an embedded member.

### Consequences

- Hazelcast is an availability dependency of every session request.
- Map configuration (backups, eviction) is set on the cluster members, not in this repository.
- Expired sessions are cleaned by an expiry listener with a purge claim, so that one pod deletes the S3 objects.

### Confirmation

Test: the multi-pod behaviour described in README section Multi-pod distribution; session lock tests in `SessionService` tests; `SchedulingPoolTest`.

## Roles and Responsibilities

### Accountable

Maintainers of ge-televerse-back, République et canton de Genève (upstream)

### Responsible

- Developers of the backend

### Support

- Operators of the Hazelcast cluster

### Consulted

### Informed

## Tags

- arch.decision
- origin.inferred

## Source

README section Multi-pod distribution; `service/SessionService.java`; `config/HazelcastConfiguration.java`; `hazelcast-client.yaml`; CONTRIBUTING.md section Conventions de code.

## Related Artifacts

### Decisions

- DEC 3f1cd951-ecbd-4ccf-a2f4-ac55a55ca3dc: Adopt principle PR17: single source of truth and explicit data ownership
- DEC 3bdaf8ca-c7ca-42e4-9b61-f456524a989d: Adopt principle PR14: stability patterns

## More Information

Adopted from the code: recorded on 2026-12-10 from the existing implementation of ge-televerse-back, and accepted because that implementation is the decision of its maintainers (République et canton de Genève).

## Updates

<!-- Newest entry first -- prepend new entries directly below this comment. -->

### 2026-12-10 08:37:00.000Z - Accepted

Accepted by the fork owner: the decision is adopted from the code of the upstream maintainers.

### 2026-12-10 08:03:00.000Z - Created

Recorded from the existing design for the architecture model of FEAT feat-1-icap-antivirus.
