---
classification: null
created: '2026-12-10T09:04:40.160+01:00'
id: 8dcb4b20-ea4b-4404-b265-b8b6ea7de618
status: accepted
type: dec
updated: '2026-12-10T10:00:42.273+01:00'
version: 1.0.0
---

# ICAP engine: probe with an EICAR canary and a not-scanning state

## Context and Problem Statement

A c-icap server that started while its clamd was unreachable still answers `OPTIONS` and returns `204` (clean) for every file until it is restarted. An `OPTIONS` probe alone therefore cannot tell a working ICAP server from one that lets everything through.

## Decision Drivers

- Fail-safe defaults (PR07): an unverified scanner must not accept files.
- Detection within one probe interval, without a request per upload.
- No EICAR literal in the source (AGENTS.md rule).

## Considered Options

Probe with `OPTIONS` plus a scan of the EICAR string built at run time; `OPTIONS` only; trust the server. For several c-icap instances behind one address (finding R2-1 of the second review of FEAT feat-1): compare each clean answer's `ISTag` with the last infected canary's (a lasting partial outage when replicas started at different signature versions); keep a set of `ISTag` values confirmed by infected canaries (uploads to a replica fail until a canary reaches it); refuse only the `ISTag` of a c-icap without engine (chosen).

## Decision Outcome

Each startup probe and each periodic re-probe (`app.antivirus.probe-interval`, 30 s) sends `OPTIONS` and then scans the EICAR canary, each step bounded by `app.antivirus.timeout`. The probe succeeds only when the canary comes back infected. The scanner holds a state: UNVERIFIED until the first infected canary, SCANNING after it, NOT_SCANNING after a clean canary or after a clean answer without `100 Continue` for a file larger than the preview. Uploads are refused as a technical failure unless the state is SCANNING.

For the `c-icap-clamav` profile, a clean answer to an upload that carries the `ISTag` of a c-icap without engine (`CI0001-1B2M2Y8AsgTpgAmY7PhCfgAA`: c-icap computes the tag once at start from its engines' versions, and without engine it is the MD5 of an empty string) is a technical failure and sets NOT_SCANNING. This holds whether one or several instances are behind the address. The test stack's healthcheck scans the canary and requires an infection, so that an instance without engine is reported unhealthy and taken out of rotation (FEAT feat-1 decision of 2026-12-10 08:55, Phase 170).

### Consequences

- A pod scans only from its first successful probe.
- A c-icap without engine is refused at its first answer by its `ISTag`, with one or several instances behind the address. Reproduced before and after (`repro/review-2/` of FEAT feat-1): before, 14 marked files passed in 8 of 12 probe intervals; after, none.
- While an instance without engine stays in rotation, each of its answers sets NOT_SCANNING until the next infected canary, so most uploads of the pod fail as unavailable. It stays fail-closed; the canary healthcheck takes such an instance out of rotation.
- Remaining limit: a server that stops scanning in another way, which its `ISTag` does not show, is seen only at the next probe. With one instance behind the address, files that fit in the preview can pass unscanned for up to `probe-interval` plus the probe duration (at most two times `app.antivirus.timeout`); the first larger file sets NOT_SCANNING. With several instances, that bound does not hold. The earlier statement "at most `probe-interval`" was wrong in both cases (finding R2-1).
- The ICAP server logs one infection per pod and probe interval; operators must not alert on those lines.

### Confirmation

Test: `IcapScannerTest` (canary states, refusal before the first infected canary without a connection, a clean answer with the `ISTag` of a server without engine), `IcapNoEngineLiveTest` against the c-icap without engine, including two instances behind one address (fails without the `ISTag` rule, passes with it), and ACC-019, ACC-020 and ACC-024 of FEAT feat-1-icap-antivirus.

## Roles and Responsibilities

### Accountable

Maintainers of ge-televerse-back (to be confirmed)

### Responsible

- Developers of the antivirus integration

### Support

- Operators of the ICAP server

### Consulted

### Informed

- Operations of the platform

## Tags

- arch.decision
- feat-1-icap-antivirus
- origin.extracted

## Source

FEAT feat-1-icap-antivirus, REQ-017 and the decisions of 2026-12-04 and 2026-12-05; `service/icap/IcapScanner.java`; README section icap engine.

## Related Artifacts

### Decisions

- DEC 0d3666b3-7545-4762-9ece-2277af259692: Adopt principle PR07: fail-safe defaults

## More Information

Taken from the recorded decisions of FEAT feat-1-icap-antivirus. Status proposed until the accountable party accepts it.

## Updates

<!-- Newest entry first -- prepend new entries directly below this comment. -->

### 2026-12-10 09:01:00.000Z - Accepted with the ISTag rule

FEAT feat-1 Phase 170 is done: a clean answer with the `ISTag` of a c-icap without engine is refused, and the test-stack healthcheck requires an infected canary. Decision Outcome, Consequences and Confirmation updated; accepted by the fork owner.

### 2026-12-10 08:28:00.000Z - Limit corrected

The stated bound of the unscanned window was wrong for several c-icap instances behind one address (second review of FEAT feat-1, finding R2-1). Consequences corrected; the fix is FEAT feat-1 Phase 170.

### 2026-12-10 08:03:00.000Z - Created

Recorded for the architecture model of FEAT feat-1-icap-antivirus.
