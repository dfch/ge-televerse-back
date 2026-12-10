---
classification: null
created: '2026-12-10T09:04:40.051+01:00'
id: 50cb5fb3-3a0d-4a24-92a1-a7237c3da791
status: accepted
type: dec
updated: '2026-12-10T09:37:32.082+01:00'
version: 1.0.0
---

# One antivirus scan before any processing, engine clamd or ICAP

## Context and Problem Statement

Every uploaded file is parsed by PDFBox, OpenCV or Ghostscript and stored on S3. Malware must be refused before any of that. Production first used a shared clamd service; some environments offer ClamAV only through an ICAP server (RFC 3507), for example c-icap.

## Decision Drivers

- A single scan per upload, whatever the file type.
- The ClamAV signature database costs several hundred MB of memory per instance.
- Deployments that keep the clamd engine must not change (FEAT feat-1 REQ-001).
- One scan policy for both protocols.

## Considered Options

Scan in `UploadController` before the image/PDF branch with a selectable engine; scan after conversion; a clamd sidecar in every pod; an ICAP-only client.

## Decision Outcome

`UploadController` calls `AntivirusService.scan` right after buffering the file and before the image or PDF branch, inside the upload bulkhead. The policy (fail-mode, scan timeout, meters, availability, probe) is in `AntivirusService`; the protocol is behind `MalwareScanner`, selected by `app.antivirus.engine`: `clamd` (default, native INSTREAM to the shared service `clamav-svc` with 2 replicas, not a sidecar) or `icap` (FEAT feat-1, `RESPMOD` with preview and `Allow: 204`). An unknown engine stops the start. An infected file gets `422 INFECTED_FILE` and never reaches S3.

### Consequences

- The antivirus is an availability dependency of uploads (fail-mode closed).
- With ICAP, files that the server does not scan come back clean, so the server must follow the documented contract (`src/test/docker/icap/README.md`).
- The upload bulkhead bounds the concurrent scans that the engine sees.

### Confirmation

Test: `UploadControllerTest` (refusals never reach storage or processing), `AntivirusServiceTest`, `ClamdScannerTest`, `IcapScannerTest`, and `AntivirusUploadIcapTest` against the real c-icap and ClamAV stack.

## Roles and Responsibilities

### Accountable

Maintainers of ge-televerse-back, République et canton de Genève (upstream)

### Responsible

- Developers of the backend

### Support

- Operators of the antivirus service

### Consulted

- Security officer

### Informed

## Tags

- arch.decision
- feat-1-icap-antivirus
- origin.inferred

## Source

README section Antivirus; FEAT feat-1-icap-antivirus (REQ-001, REQ-002, REQ-006, REQ-009); `controller/UploadController.java`; `service/AntivirusService.java`; `config/AntivirusConfiguration.java`.

## Related Artifacts

### Decisions

- DEC 0d3666b3-7545-4762-9ece-2277af259692: Adopt principle PR07: fail-safe defaults
- DEC 67dbfeeb-0075-4076-9ab1-be6d4114546d: Adopt principle PR04: explicit interfaces
- DEC e25db15e-85d1-46f3-903a-192fcbc848fc: Adopt principle PR06: defence in depth

## More Information

Adopted from the code: recorded on 2026-12-10 from the existing implementation of ge-televerse-back, and accepted because that implementation is the decision of its maintainers (République et canton de Genève).

## Updates

<!-- Newest entry first -- prepend new entries directly below this comment. -->

### 2026-12-10 08:37:00.000Z - Accepted

Accepted by the fork owner: the decision is adopted from the code of the upstream maintainers.

### 2026-12-10 08:03:00.000Z - Created

Recorded from the existing design for the architecture model of FEAT feat-1-icap-antivirus.
