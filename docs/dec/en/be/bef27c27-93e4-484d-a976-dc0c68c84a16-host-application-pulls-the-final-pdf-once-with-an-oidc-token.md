---
classification: null
created: '2026-12-10T09:04:40.354+01:00'
id: bef27c27-93e4-484d-a976-dc0c68c84a16
status: accepted
type: dec
updated: '2026-12-10T09:37:32.233+01:00'
version: 1.0.0
---

# Host application pulls the final PDF once, with an OIDC token

## Context and Problem Statement

After finalization, the composite PDF must reach the host application that embeds GE-Televerse, and no one else. The browser knows the documentId; the host application authenticates with the State's identity provider.

## Decision Drivers

- Only the host application may read the final PDF.
- The PDF holds personal data and should not stay on storage longer than needed.
- The browser-side flow must not carry the host application's credentials.

## Considered Options

The host application pulls the PDF with an OIDC JWT and the PDF is deleted after one successful read; the backend pushes the PDF to the host; the browser downloads and forwards it.

## Decision Outcome

`GET /api/documents/{documentId}` requires a JWT validated against the JWKS of the identity provider, with the audience `AEL.TELEVERSE`. The documentId reaches the host through the SSE event `session-complete`, the SPA and the web component. After the response is written, the PDF is deleted from S3; a second call gets `410 Gone`. If the write fails, the PDF stays and a retry can succeed. All other routes are `permitAll` and protected by CORS and the same-origin lock.

### Consequences

- The identity provider is a dependency of the retrieval.
- The documentId is a capability inside the browser flow; the JWT is the security boundary.

### Confirmation

Test: `DocumentControllerTest` (missing or invalid JWT `401`, wrong format `400`, second read `410`, deletion after a successful write).

## Roles and Responsibilities

### Accountable

Maintainers of ge-televerse-back, République et canton de Genève (upstream)

### Responsible

- Developers of the backend

### Support

- Operators of the identity provider

### Consulted

- Developers of host applications

### Informed

## Tags

- arch.decision
- origin.inferred

## Source

README section Retrieving the final PDF (OIDC proxy); `controller/DocumentController.java`; `config/ResourceServerConfiguration.java`; `application.yml` (`app.security`).

## Related Artifacts

### Decisions

- DEC e25db15e-85d1-46f3-903a-192fcbc848fc: Adopt principle PR06: defence in depth
- DEC 67dbfeeb-0075-4076-9ab1-be6d4114546d: Adopt principle PR04: explicit interfaces

## More Information

Adopted from the code: recorded on 2026-12-10 from the existing implementation of ge-televerse-back, and accepted because that implementation is the decision of its maintainers (République et canton de Genève).

## Updates

<!-- Newest entry first -- prepend new entries directly below this comment. -->

### 2026-12-10 08:37:00.000Z - Accepted

Accepted by the fork owner: the decision is adopted from the code of the upstream maintainers.

### 2026-12-10 08:03:00.000Z - Created

Recorded from the existing design for the architecture model of FEAT feat-1-icap-antivirus.
