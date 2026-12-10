---
classification: null
created: '2026-12-10T09:03:38.494+01:00'
id: 67dbfeeb-0075-4076-9ab1-be6d4114546d
status: accepted
type: dec
updated: '2026-12-10T09:37:31.785+01:00'
version: 1.0.0
---

# Adopt principle PR04: explicit interfaces

## Context and Problem Statement

The backend is used by a web component and a single-page application from another repository, by host applications of other teams, and it talks to an antivirus engine that can be replaced. Each of these boundaries needs a stated contract. The architecture needs a stated rule (principle library entry PR04 of TXT d08f245d).

## Decision Drivers

- Consumers in other repositories and teams.
- Two antivirus protocols behind one policy.
- Error codes that clients act on.

## Considered Options

Written contracts at every boundary (OpenAPI, interface types, documented server-side contracts); implicit contracts in code only.

## Decision Outcome

Adopt PR04, explicit interfaces: the REST API is described in `docs/openapi/openapi-ge-televerse.yaml` and `docs/api.md` with its error codes; the antivirus protocol sits behind the Java interface `MalwareScanner`, with `ClamdScanner` and `IcapScanner` as implementations; the ICAP server-side contract is written down in `src/test/docker/icap/README.md` and checked by the live tests. Scope: general.

### Consequences

- An API change updates the OpenAPI file and both API documents (CONTRIBUTING.md, section Proposer une évolution).
- A new antivirus protocol is a new `MalwareScanner`, with no change to the policy.

### Confirmation

Test: the OpenAPI file regenerates without a diff (`mvn verify -Popenapi-generation`); `AntivirusServiceTest` runs the policy against a mock `MalwareScanner`; `AntivirusUploadIcapTest` checks the server-side contract against the real stack.

## Roles and Responsibilities

### Accountable

Maintainers of ge-televerse-back, République et canton de Genève (upstream)

### Responsible

- Developers of the backend

### Support

### Consulted

- Developers of the front end and of host applications

### Informed

## Tags

- arch.principle
- general
- origin.inferred

## Source

Principle library of TXT d08f245d-03d4-4376-9cbd-b00d0dd93ed8, entry PR04. Evidence: `docs/openapi/`, `docs/api.md`, `service/MalwareScanner.java`, `src/test/docker/icap/README.md`.

## More Information

Adopted from the code: recorded on 2026-12-10 from the existing implementation of ge-televerse-back, and accepted because that implementation is the decision of its maintainers (République et canton de Genève).

## Updates

<!-- Newest entry first -- prepend new entries directly below this comment. -->

### 2026-12-10 08:37:00.000Z - Accepted

Accepted by the fork owner: the decision is adopted from the code of the upstream maintainers.

### 2026-12-10 08:03:00.000Z - Created

Recorded from the existing design for the architecture model of FEAT feat-1-icap-antivirus.
