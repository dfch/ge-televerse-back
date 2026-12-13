---
classification: null
created: '2026-12-10T17:37:08.510+01:00'
id: 770da94e-6531-40c9-8f20-718532343d8d
status: draft
type: txt
updated: '2026-12-13T19:37:53.389+01:00'
version: 1.0.0
---

# Upstream pull request: ICAP antivirus engine (draft)

Draft of the pull request of FEAT feat-1-icap-antivirus to the GE repository. This English text is the version for review. The pull request is sent in French: the French variant of this document (`docs/txt/fr/77/`) holds the text that goes to GE, and it must say the same as this one.

- Target repository: `republique-et-canton-de-geneve/ge-televerse-back`, branch `opensource` (the public repository has no `develop` branch).
- Source branch: `dfch/ge-televerse-back:feat-1-icap-antivirus-upstream` (4 commits on `opensource`@ce70536).

## Pull request title

feat(antivirus): ICAP engine (RFC 3507) as an alternative to clamd

## Pull request body

Closes #1

### Summary

Today the backend scans uploads with clamd only. This PR adds a second option: scan through an ICAP server (RFC 3507), for example c-icap in front of ClamAV. You choose the engine with `app.antivirus.engine`. The default stays `clamd`, so existing deployments do not have to change anything.

Changes in the code:

- `AntivirusService` keeps the rules that apply to both engines: fail-mode, scan timeout, metrics and probe. The protocol moves behind a new interface, `MalwareScanner`, with two implementations: `ClamdScanner` (the current behaviour) and `IcapScanner`.
- The ICAP client is non-blocking and uses Reactor Netty, which is already on the classpath. There is no new dependency. It sends `RESPMOD` with a preview and `Allow: 204` and opens one connection per scan. TLS is optional; when it is on, the client checks the certificate against the SSL bundle and checks the host name.

### Risks

The main risk of ICAP is this: when an ICAP server does not scan a file, it usually answers "clean". Most of the code in this PR is there to detect that case. The risks that remain:

1. **A misconfigured ICAP server lets files through without a scan.** Examples: a file type that is not in `ScanFileTypes`, a size limit below the upload ceiling, c-icap started before clamd, `PassOnError on`. The backend cannot see most of these from outside. The protection is the server-side contract below. The backend also checks what it can: every probe scans the EICAR string and requires an infection, and with c-icap it refuses a clean answer from a c-icap without engine (known `ISTag`) and a `204` given right after the preview without `100 Continue`.
2. **A server that stops scanning is detected only at the next probe.** With one instance behind the address, files up to the preview size (1024 bytes for c-icap) can pass unscanned for up to `app.antivirus.probe-interval` (30 s by default) plus the probe duration (at most 2 × `app.antivirus.timeout`). With several instances behind one address, there is no such limit: a probe that reaches a healthy instance makes the pod accept scans again, also from the broken one. Here only the readiness and liveness probe of the contract protects, because it takes the broken instance out.
3. **With `fail-mode: open`, these checks do not block.** Each check above reports a technical failure. In `open` mode, a technical failure means the upload is accepted without a scan. With ICAP, keep `fail-mode: closed` (the production default).
4. **The checks can stop all uploads on a pod.** After a clean canary, or a clean answer from a c-icap without engine, the pod refuses every upload with `503 ANTIVIRUS_UNAVAILABLE` until a probe gets an infected canary again. A pod that starts while the ICAP server is down refuses uploads until its first successful probe. This is intended (fail closed), but for users it is an outage. Alert when `televerse.av.available` stays at 0.
5. **The canary appears as an infection in the ICAP server logs**, once per pod and per `probe-interval`. Alerts on those logs must ignore it, or they fire all the time.
6. **Only one ICAP server is supported.** The only profile is `c-icap-clamav`, tested with c-icap 0.5.10, c-icap-modules 0.5.7 and ClamAV 1.5. The `ISTag` and `100 Continue` checks are specific to c-icap. Other ICAP servers are not supported.
7. **The tests against a real ICAP server need Docker and do not run in CI.** In a normal `mvn test` they are skipped, so a regression on that path is found only by someone who starts the test stack (commands below).
8. **The clamd path changes too.** clamd is the default, so every deployment runs the new `ClamdScanner`. The existing clamd tests run unchanged against it. There is also a new log message: if `app.antivirus.max-stream-size` is below `app.limits.multipart-ceiling`, the backend now logs an ERROR at startup (it still starts). That setting makes clamd cut large files, so the message can appear on a deployment that already has this problem.
9. **No connection pooling.** Each scan opens a new connection, and with TLS a new handshake. This was not measured under load.

### Server-side ICAP contract

The ICAP server must follow this configuration. It is described in the README (section Antivirus) and in `src/test/docker/icap/README.md`.

- c-icap starts after clamd, and restarts if clamd was not there when it started.
- A readiness and liveness probe scans the EICAR canary and requires an infection. An `OPTIONS` request is not enough.
- c-icap and clamd share the clamd socket.
- Path `avscan` without size limit.
- `ScanFileTypes` covers every format.
- `PassOnError off`.
- clamd: `MaxFileSize` and `MaxScanSize` at least the upload ceiling, with `AlertExceedsMax yes`.

### Changes to the API, the configuration and the metrics

- API: no change. Same routes, same error codes (`422 INFECTED_FILE`, `503 ANTIVIRUS_UNAVAILABLE`).
- Configuration: new properties `app.antivirus.engine` (`clamd` by default) and `app.antivirus.icap.*` (host, port `1344`, path `avscan`, TLS, SSL bundle, profile `c-icap-clamav`). Environment variables: `ANTIVIRUS_ENGINE`, `ANTIVIRUS_ICAP_HOST`, `ANTIVIRUS_ICAP_PORT`, `ANTIVIRUS_ICAP_SERVICE`, `ANTIVIRUS_ICAP_TLS`. An unknown value of `engine` stops the startup.
- Metrics: the names and labels of `televerse.av.*` do not change. With ICAP, the gauge `televerse.av.available` is also 0 when the canary comes back clean.

### Tests

- Unit tests run against a fake ICAP server. It replays exchanges recorded on c-icap 0.5.10, c-icap-modules 0.5.7 and ClamAV 1.5.
- Live tests run against the stack in `src/test/docker/icap/`: c-icap with and without engine, and ClamAV. The test files carry a test signature, not EICAR. Without `ICAP_TEST_ENDPOINT` these tests are skipped; with `-Dicap.it.required=true` they fail instead.
- Full suite on this branch, with the stack and `-Dicap.it.required=true`: 727 tests, 0 failures, 0 skipped. The three live test classes ran. `mvn dependency:tree` is unchanged.

```bash
docker compose -f src/test/docker/icap/compose.yaml up -d --build --wait
docker compose -f src/test/docker/icap/compose.yaml --profile no-engine up -d c-icap-no-engine
ICAP_TEST_ENDPOINT=127.0.0.1:1344 ICAP_TEST_NO_ENGINE_ENDPOINT=127.0.0.1:1345 mvn test -Dicap.it.required=true
docker compose -f src/test/docker/icap/compose.yaml --profile no-engine down -v
```

### Contents of the pull request

Four commits. You can review each one alone:

1. `feat(antivirus)`: the code, and the existing `AntivirusServiceTest` adapted to it (28 files). This commit builds and passes its tests on its own.
2. `test(antivirus)`: the new tests, the recorded exchanges and the test stack (58 files).
3. `docs(antivirus)`: README, SECURITY, CHANGELOG, `docs/api.md`.
4. `docs(specmgr)`: the plan of the feature and an architecture description of the backend, in `.specmgr/`, `docs/dec/`, `docs/svg/` and `docs/txt/`. These are working documents. The code refers to them by identifiers (`REQ-…`, `ACC-…`). The 24 diagrams in `docs/svg/` (C4 views, sequence and class diagrams) are generated from the architecture model; if you do not want them, they can be removed. Two small scripts come with the plan: one checks the build tools (Maven on Java 21, `gs`, Docker), the other is a raw ICAP client that prints every ICAP status line of a `RESPMOD`, to check on your own c-icap that it answers `100 Continue` before judging a large file. The code does not need this commit: if you do not want these documents in the repository, drop it.

The code files that this PR adds start with a short SPDX header: the copyright line and `SPDX-License-Identifier: Apache-2.0`. The 12 existing files that it changes get the same header, with `État de Genève` (as in `NOTICE`) as the first copyright holder. The rest of the repository has no such headers; if you prefer none, they can be removed.

## Points to review (not part of the pull request)

1. Settled: "Closes #1". GitHub closes the issue only when GE merges the pull request into `opensource`, its default branch (user decision of 2026-12-13).
2. Settled: the generated Structurizr site (`arch/static/`, 26 files, 54,000 lines, with third-party JavaScript such as JointJS under MPL-2.0) is not in the pull request; `bin/build.sh` rebuilds it, and the upstream copy ignores it. Commit 4 now has 82 files and about 7,900 lines. The body still says it can be dropped.
3. Settled: the pull request, its commits and their files do not mention agents, LLMs or SpecMgr (user decision of 2026-12-13). Prose only: the folder `.specmgr/`, the metadata block of the SVG files, the SVG import script and the commit scope `docs(specmgr)` stay. The plan still names the fork and its issues.
4. Settled: the adapted `AntivirusServiceTest` moved from commit 2 to commit 1, so each commit builds and passes its tests (commit 1 alone: 484 tests, 0 failures; all four: 727). The final tree is unchanged (user decision of 2026-12-13).
5. Settled: the findings disclosed privately are neither in the pull request nor in its commits. Five passages of the plan and the architecture description that pointed to such a finding, or said that a private register exists, are removed, here and in the fork; their text is kept in the private threat model. Risk 1 names configuration errors in general terms only.
6. Settled: the body does not mention a production environment (user decision of 2026-12-13).
7. Settled: commit 4 contains `arch/bin/` (the scripts that build the architecture site) and two of the three scripts of the feature's `bin/`, the verify script and the raw ICAP client. The install script stays in the fork (Decisions Made of the plan, 2026-12-12 07:40).

## Updates

<!-- Newest entry first -- prepend new entries directly below this comment. -->

### 2026-12-13 14:12:00.000Z - SPDX headers

The body says that the added code files carry an SPDX header and that the 12 changed files of GE carry the same header with `État de Genève` first. The French variant says the same.

### 2026-12-13 13:40:00.000Z - No mention of agents, LLMs or SpecMgr

The body no longer names specmgr in the item of commit 4. Review point 3 settled. The French variant says the same.

### 2026-12-12 07:40:00.000Z - Two plan scripts in commit 4

Commit 4 now holds the verify script and the raw ICAP client of the feature's `bin/` (108 files). The body says what they are for. Review point 7 settled. The French variant says the same.

### 2026-12-11 06:20:00.000Z - Body rewritten, risks section added

Body rewritten in shorter sentences. New section "Risks" with nine risks, taken from the README of the branch and the plan: misconfigured server, detection delay (also with several instances), `fail-mode: open`, outage of a pod, canary in the server logs, c-icap only, live tests not in CI, clamd path, no connection pooling. Server-side contract as a list, completed with the restart of c-icap and `PassOnError off`. "Known limits" merged into "Risks". Review points 5 to 7 added. The French variant says the same.

### 2026-12-10 16:37:00.000Z - Created

Draft of the upstream pull request (Task 150.130 of FEAT feat-1-icap-antivirus), English version for review; the French variant holds the text sent to GE.
