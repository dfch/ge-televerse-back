---
classification: null
created: '2026-12-03T14:24:22.999+01:00'
id: feat-1-code-review
status: done
type: feat
updated: '2026-12-03T15:40:43.615+01:00'
version: 1.0.0
---

# Feature: Code review of the code base

## Plan

### Overview

A full review of the code base at upstream `opensource`@b9d4b9f (`sync: develop@6ff834f`), similar in depth to the feat-reviewer agent but covering the whole code base instead of one feature diff. The output is a ranked list of verified findings, and a GitHub issue for each confirmed finding worth fixing. Fixes are separate work items; this feature only finds and records.

GitHub issue: dfch/ge-televerse-back#1.

### Requirements

- REQ-001: A baseline run of `mvn test` is recorded with Ghostscript, OpenCV and ONNX Runtime available, together with the list of tests that skipped themselves.
- REQ-002: The dependency tree is checked for known vulnerabilities, including the versions pinned on purpose (Hazelcast 5.4.0, javacpp 1.5.11, ONNX Runtime 1.20.0).
- REQ-003: The review covers these areas: security; reactive correctness; the processing pipeline; storage and sessions; tests and documentation.
- REQ-004: Each finding states the file and line, the defect, a concrete failure scenario, and a severity.
- REQ-005: Each finding is checked independently before it is reported; findings that do not hold up are dropped.
- REQ-006: The review takes into account the rules documented in `AGENTS.md`, CONTRIBUTING.md and the POM comments, and does not report deliberate choices documented there as defects (for example, the S3 client ignoring proxy settings, or the pinned Hazelcast version).
- REQ-007: The review does not change any file in the repository.

### Acceptance Criteria

- [x] ACC-001: The baseline report lists the test count, failures, and every skipped test with its reason.
- [ ] ACC-002: The report covers each area in REQ-003, or states that an area has no findings.
- [ ] ACC-003: Every reported finding has file, line, failure scenario, severity and verification verdict.
- [ ] ACC-004: Each confirmed finding worth fixing has a GitHub issue on dfch/ge-televerse-back, linked from the report.
- [ ] ACC-005: Findings that affect feat-1-icap-antivirus are listed in that FEAT.

### Scope

#### Included

- All Java sources and tests under `src/`.
- `pom.xml`, `application*.yml`, `Dockerfile`.
- `README.md`, `docs/api.md` and `docs/openapi/openapi-ge-televerse.yaml`, compared with the code.

#### Explicitly Out Of Scope

- Fixing findings (separate issues and branches).
- The production image, CI pipeline and deployment manifests, which live in the State's private repository.
- The front end, web component and SPA (separate repositories).
- Load or penetration testing against a running deployment.

### Dependencies

#### Depends On

- A machine with `gs`, OpenCV and ONNX Runtime natives for the baseline (Linux x86_64).

#### Blocks

- Task 100.120 of feat-1-icap-antivirus.

### Design Notes

**Areas and what to look for.**

- Security: JWT/OIDC validation and audience, CORS and the same-origin filter, upload token entropy and lifetime, rate limiting and admission control, the one-shot document download, input validation of uploaded files, log masking.
- Reactive correctness: blocking calls on the Netty event loop, Hazelcast `IMap.lock()` thread affinity, timeouts, error propagation, resource cleanup on cancel.
- Processing pipeline: Ghostscript process arguments and limits, PDFBox, OpenCV and ONNX memory use, temp-file cleanup, decompression bombs.
- Storage and sessions: S3 calls and retries, session expiry, races between upload, edit, merge and finalize, SSE lifecycle and heartbeats.
- Tests and docs: coverage gaps on error paths, tests that pass without the native libraries, mismatches between README, `docs/api.md`, OpenAPI and the code.

**Method.** One reviewer per area runs in parallel, then a separate verifier checks each finding without seeing the reviewer's reasoning. This is about 5 to 10 agents. Confirmed findings become GitHub issues.

### Related Decisions

- Open: severity scale (proposed: important, pre-existing, nit, as used by the code-review tooling).

### Task List

#### Phase 100: Baseline

- [x] Task 100.100: Check that `gs`, OpenCV and ONNX Runtime are available, and run `mvn test`. Scripts `bin/100-100-00` to `bin/100-100-02` (container `maven:3.9-eclipse-temurin-21` + Ghostscript 10.02.1, source exported from b9d4b9f outside the repo).
- [x] Task 100.110: Record test count, failures and skipped tests with reasons. `bin/logs/100110-b9d4b9f-test-summary.md`: 35 suites, 453 tests, 0 failures, 0 errors, 0 skipped.
- [x] Task 100.120: Dependency SBOM and OSV query implemented (`bin/100-120-00`, `bin/100-120-01`).

#### Phase 110: Review

- [x] Task 110.100: Review security.
- [x] Task 110.110: Review reactive correctness.
- [x] Task 110.120: Review the processing pipeline.
- [x] Task 110.130: Review storage and sessions.
- [x] Task 110.140: Review tests and documentation.

#### Phase 120: Verification and reporting

- [x] Task 120.100: Verify each finding independently.
- [x] Task 120.110: Ranked report written and kept with the review working files (not committed to this repository).
- [x] Task 120.120: Improvement findings filed as 7 grouped issues dfch/ge-televerse-back#4-#10.
- [x] Task 120.130: AV-related findings (R8, CFG-1, TEST-3, TEST-5) carried into feat-1-icap-antivirus Task 100.120.

## Progress

### Current Status

**As of 2026-12-03 (CLOSED)**: Review complete and closed. Baseline green (453 tests, none skipped). Five areas reviewed with independent verification. Improvement findings filed as dfch/ge-televerse-back#4-#10. The detailed review notes are kept with the review working files and are not committed to this repository. AV-related items are carried into feat-1-icap-antivirus Task 100.120.

### Blockers

- None.

### Updates

<!-- Newest entry first -- prepend new entries directly below this comment. -->

#### 2026-12-03 15:30:00.000Z - Closed

Review finished and the FEAT closed on the owner's instruction. Status set to done. Acting on the findings is separate future work.

#### 2026-12-03 14:50:00.000Z - Reviews and verification done

Five area reviews with independent verification (including container experiments) were consolidated into a ranked report, which is kept with the review working files and not committed to this repository. Improvement items were filed as issues.

#### 2026-12-03 14:05:00.000Z - Phase 100 baseline done

Container JDK 21.0.12, Maven 3.9.16, Ghostscript 10.02.1 (the host has JDK 25 and no Maven). `mvn test` on b9d4b9f: 35 suites, 453 tests, 0 failures, 0 errors, 0 skipped, so the Ghostscript, OpenCV and ONNX tests ran. The changelog's "333 tests" is older. Docker on this host is rootless: the scripts run as container root, which maps to the calling user.

Dependency SBOM and OSV query were run; the detailed results are kept with the review working files and not committed to this repository.

#### 2026-12-03 13:25:00.000Z - Created

Plan drafted for a review of upstream `opensource`@b9d4b9f.

### Decisions Made

<!-- Newest entry first -- prepend new entries directly below this comment. -->

#### 2026-12-03 13:25:00.000Z - Review before ICAP implementation

The review runs first, so its findings on `AntivirusService` and `UploadController` can shape feat-1-icap-antivirus.

### Related PRs / Commits

- None yet.
