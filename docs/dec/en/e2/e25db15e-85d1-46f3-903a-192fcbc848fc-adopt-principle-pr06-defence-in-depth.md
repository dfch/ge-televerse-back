---
classification: null
created: '2026-12-10T09:03:38.572+01:00'
id: e25db15e-85d1-46f3-903a-192fcbc848fc
status: accepted
type: dec
updated: '2026-12-10T09:37:31.860+01:00'
version: 1.0.0
---

# Adopt principle PR06: defence in depth

## Context and Problem Statement

The upload endpoints accept files from anonymous internet users, and the final PDF must reach only the host application that owns the session. No single control is complete. The architecture needs a stated rule (principle library entry PR06 of TXT d08f245d).

## Decision Drivers

- Untrusted files processed by complex parsers.
- Anonymous session creation from public web pages.
- Documents with personal data of citizens.

## Considered Options

Several independent layers of control; one strong control at the edge.

## Decision Outcome

Adopt PR06, defence in depth: controls are layered so that one failure does not expose the asset. At the edge: the State firewall, CORS and the same-origin lock, a rate limit and one session per origin IP. On the content: extension check, antivirus scan before processing, Ghostscript with `-dSAFER` in a child process. On retrieval: an OIDC JWT with the audience `AEL.TELEVERSE`, and single-use deletion of the final PDF. Scope: general.

### Consequences

- Each layer is configured and tested on its own; a weak layer is a finding, not a reason to drop the others.
- The threat model of the architecture description names, for each threat, the layers that address it.

### Confirmation

Test: the security tests of the controllers (`SameOriginWebFilter`, CORS, `DocumentControllerTest` for the JWT and the single use, `UploadControllerTest` for extension and antivirus refusals) pass; the threat model maps each threat to its controls.

## Roles and Responsibilities

### Accountable

Maintainers of ge-televerse-back, République et canton de Genève (upstream)

### Responsible

- Developers of the backend

### Support

- Operations of the platform

### Consulted

- Security officer

### Informed

## Tags

- arch.principle
- general
- origin.inferred

## Source

Principle library of TXT d08f245d-03d4-4376-9cbd-b00d0dd93ed8, entry PR06. Evidence: `config/SecurityConfiguration.java`, `config/SameOriginWebFilter.java`, `config/CorsConfig.java`, `service/OriginatorResolver.java`, `service/IpSessionRateLimiter.java`, `controller/UploadController.java`, `service/GhostscriptService.java`, `controller/DocumentController.java`, `SECURITY.md`.

## More Information

Adopted from the code: recorded on 2026-12-10 from the existing implementation of ge-televerse-back, and accepted because that implementation is the decision of its maintainers (République et canton de Genève).

## Updates

<!-- Newest entry first -- prepend new entries directly below this comment. -->

### 2026-12-10 08:37:00.000Z - Accepted

Accepted by the fork owner: the decision is adopted from the code of the upstream maintainers.

### 2026-12-10 08:03:00.000Z - Created

Recorded from the existing design for the architecture model of FEAT feat-1-icap-antivirus.
