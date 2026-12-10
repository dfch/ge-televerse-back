---
classification: null
created: '2026-12-10T09:02:49.129+01:00'
id: 0d3666b3-7545-4762-9ece-2277af259692
status: accepted
type: dec
updated: '2026-12-10T09:37:31.487+01:00'
version: 1.0.0
---

# Adopt principle PR07: fail-safe defaults

## Context and Problem Statement

GE-Televerse receives files from the public internet and passes them to parsers (PDFBox, OpenCV, Ghostscript) and to storage. When a safety mechanism such as the antivirus scan cannot give a verdict, the system must decide whether the file goes on or is refused. The architecture needs a stated rule for that default (principle library entry PR07 of TXT d08f245d, after Saltzer and Schroeder).

## Decision Drivers

- Untrusted input from anonymous users (Security perspective).
- An antivirus engine that can be unreachable, slow, or running without signatures.
- Operations must be able to see a degraded state and decide on it.

## Considered Options

Fail-closed by default with an explicit, configurable fail-open; fail-open by default; no configuration (always fail-closed).

## Decision Outcome

Adopt PR07, fail-safe defaults: when a protective check cannot decide, the default refuses. The antivirus scan runs before any processing, and `app.antivirus.fail-mode` defaults to `closed` (`503 ANTIVIRUS_UNAVAILABLE`); `open` is an explicit operations decision and never accepts a confirmed infection. With the ICAP engine, a pod refuses uploads until a probe has seen the EICAR canary come back infected. Scope: general.

### Consequences

- An antivirus outage makes uploads fail; the engine is an availability dependency that must be monitored (`televerse.av.available`).
- Defaults in configuration records (`AntivirusProperties`) are the safe values; a missing setting never weakens protection.

### Confirmation

Test: `AntivirusServiceTest` and `UploadControllerTest` show that with `fail-mode=closed` a technical failure gives `503` and the file reaches neither storage nor processing, and that an infected verdict is refused with both fail-modes; `IcapScannerTest` shows that a scan before the first infected canary is refused without a connection.

## Roles and Responsibilities

### Accountable

Maintainers of ge-televerse-back, République et canton de Genève (upstream)

### Responsible

- Developers of the antivirus integration

### Support

### Consulted

- Operations of the platform

### Informed

- Security officer

## Tags

- arch.principle
- general
- origin.inferred

## Source

Principle library of TXT d08f245d-03d4-4376-9cbd-b00d0dd93ed8, entry PR07. Evidence in the code: `config/AntivirusProperties.java` (default `FailMode.CLOSED`), `service/AntivirusService.java`, `service/icap/IcapScanner.java` (canary state), README section Antivirus.

## More Information

Adopted from the code: recorded on 2026-12-10 from the existing implementation of ge-televerse-back, and accepted because that implementation is the decision of its maintainers (République et canton de Genève).

## Updates

<!-- Newest entry first -- prepend new entries directly below this comment. -->

### 2026-12-10 08:37:00.000Z - Accepted

Accepted by the fork owner: the decision is adopted from the code of the upstream maintainers.

### 2026-12-10 08:03:00.000Z - Created

Recorded from the existing design for the architecture model of FEAT feat-1-icap-antivirus.
