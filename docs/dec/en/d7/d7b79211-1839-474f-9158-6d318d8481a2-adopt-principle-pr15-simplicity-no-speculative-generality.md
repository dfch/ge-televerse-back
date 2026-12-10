---
classification: null
created: '2026-12-10T09:03:38.639+01:00'
id: d7b79211-1839-474f-9158-6d318d8481a2
status: accepted
type: dec
updated: '2026-12-10T09:37:31.924+01:00'
version: 1.0.0
---

# Adopt principle PR15: simplicity, no speculative generality

## Context and Problem Statement

The backend has a strict production classpath (no Jackson 2, no springdoc, no log4j-api in production, enforced by `ProductionClasspathTest`) and pins several dependencies for security reasons. Every new library adds review, CVE tracking and revalidation on Linux and Windows. The architecture needs a stated counterweight to design for change (principle library entry PR15 of TXT d08f245d).

## Decision Drivers

- A small, reviewed dependency set.
- Native libraries (OpenCV, ONNX Runtime) that must be revalidated before any bump.
- A public open-source code base that external maintainers review.

## Considered Options

Prefer the libraries already on the classpath and the smallest design that meets the requirement; add a library for each new protocol or feature.

## Decision Outcome

Adopt PR15, simplicity: a feature uses what is already on the classpath when that is enough, and adds an abstraction only where a second implementation exists. Example: the ICAP client of FEAT feat-1 is built on Reactor Netty, already present, and adds no dependency (REQ-013, ACC-009); the `MalwareScanner` abstraction exists because there are two engines. Scope: general. Counterweight to PR05 (not adopted).

### Consequences

- Protocol code such as the ICAP codec is maintained in this repository.
- A new dependency needs a reason in the feature plan.

### Confirmation

Test: `ProductionClasspathTest` passes, and `mvn dependency:tree` before and after a feature shows no unplanned dependency (as checked for ACC-009 of FEAT feat-1).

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

Principle library of TXT d08f245d-03d4-4376-9cbd-b00d0dd93ed8, entry PR15. Evidence: `pom.xml` comments, `ProductionClasspathTest`, AGENTS.md section Dependency gotchas, FEAT feat-1-icap-antivirus REQ-013.

## More Information

Adopted from the code: recorded on 2026-12-10 from the existing implementation of ge-televerse-back, and accepted because that implementation is the decision of its maintainers (République et canton de Genève).

## Updates

<!-- Newest entry first -- prepend new entries directly below this comment. -->

### 2026-12-10 08:37:00.000Z - Accepted

Accepted by the fork owner: the decision is adopted from the code of the upstream maintainers.

### 2026-12-10 08:03:00.000Z - Created

Recorded from the existing design for the architecture model of FEAT feat-1-icap-antivirus.
