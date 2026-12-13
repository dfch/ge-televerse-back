---
classification: null
created: '2026-12-03T14:23:35.129+01:00'
id: feat-1-icap-antivirus
status: progress
type: feat
updated: '2026-12-13T20:43:55.972+01:00'
version: 1.0.0
---

# Feature: ICAP (RFC 3507) support for the antivirus scan

## Plan

### Overview

Today `AntivirusService` scans every upload by talking the native clamd INSTREAM protocol (TCP 3310) through `xyz.capybara:clamav-client`. This feature adds ICAP (RFC 3507) as a second, selectable scan protocol, so the backend can use an ICAP anti-malware gateway. The first target is ClamAV behind c-icap, using the `virus_scan` module of c-icap-modules with its `clamd_mod` engine. Commercial ICAP engines are a later extension through a vendor profile.

Everything around the protocol stays unchanged: one scan per upload, before the image/PDF branch, the `fail-mode` policy, the `422 INFECTED_FILE` and `503 ANTIVIRUS_UNAVAILABLE` errors, the startup probe and periodic re-probe, and the names and labels of the `televerse.av.*` metrics. The API contract does not change.

The main risk is a false negative: a file that the ICAP server does not scan (too large, file type not selected, engine not available, scan answer sent early) and that the client takes as clean. The plan treats this the same way the clamd path treats `StreamMaxLength`: a documented configuration contract on the server side, a strict reading of responses on the client side, and tests that prove the whole file is scanned.

GitHub issues: republique-et-canton-de-geneve/ge-televerse-back#1 (upstream, gives this FEAT its number) and dfch/ge-televerse-back#3 (fork tracking). The work is meant to go upstream as a PR to republique-et-canton-de-geneve/ge-televerse-back, so it follows upstream conventions (CONTRIBUTING.md): French commits, comments and docs; Conventional Commits; CHANGELOG `[Non publié]`; no unnecessary dependency.

### Requirements

- REQ-001: A configuration property `app.antivirus.engine` selects the scan protocol, with the values `clamd` and `icap`. The default is `clamd`, so existing deployments keep their behaviour without any configuration change. An unknown value stops the application at startup.
- REQ-002: With `engine=icap`, each upload is sent with a `RESPMOD` request to `icap://<host>:<port>/<service>`, with a `Host` header. The encapsulated message has a synthetic HTTP request header (`GET` of a fixed path, built without user input), a synthetic HTTP response header (`HTTP/1.1 200 OK`, `Content-Type`, `Content-Length`), and the file as chunked response body. The `Encapsulated` header gives the exact byte offsets (`req-hdr=0, res-hdr=N, res-body=M`).
- REQ-003: The client sends `Allow: 204` in every `RESPMOD` request. When the server announced `Preview` in its last `OPTIONS` response, the client sends a preview of that size, ends it with `0; ieof` when the whole file fits in the preview, and then accepts either `100 Continue` (send the rest), `204`, or a final response. A final response that arrives while the client is still sending the body is read and used; the resulting broken pipe or reset is not a technical failure.
- REQ-004: The verdict is decided from the ICAP status, the infection headers, and the encapsulated HTTP status, never by comparing bodies:
  - `204 No Content`: clean.
  - `200 OK` with any infection header of the vendor profile: infected.
  - `200 OK` whose encapsulated HTTP status is not `200` (for example `403`, or a redirect to a block page): infected.
  - `200 OK` with encapsulated status `200`, no infection header, and a complete chunked body (terminating zero-size chunk received): clean.
  - `200 OK` whose chunked body ends without the terminating chunk, any other ICAP status, a timeout, a connection failure or a protocol error: technical failure.
- REQ-005: An infected verdict raises `InfectedFileException` carrying the signature names parsed from the infection headers of the vendor profile. The parser handles folded (multi-line) headers and the `X-Infection-Found` structure (`Type=…; Resolution=…; Threat=<name>;`). When the header is present but cannot be parsed, the verdict is still infected, with the signature `UNKNOWN`. This holds regardless of `fail-mode`.
- REQ-006: A technical failure follows the existing `app.antivirus.fail-mode` (`closed` gives `503 ANTIVIRUS_UNAVAILABLE`, `open` lets the upload through and logs an ERROR, as ACC-004 states).
- REQ-007: The startup probe and the periodic re-probe send ICAP `OPTIONS`, are bounded by `app.antivirus.timeout` for each step (the `OPTIONS`, then the canary of REQ-017, so at most twice that value), and update the `televerse.av.available` gauge. The bound is a real one (finding R8 of FEAT feat-1-code-review): the connect timeout is set on the channel (`CONNECT_TIMEOUT_MILLIS`) from `app.antivirus.timeout`, a timeout closes the connection, and no thread waits for a hung server. The client opens a new connection for each request (no connection pool), so the host name is resolved again once the DNS record TTL has expired (Reactor Netty's default resolver honours the TTL, see Design Notes "Facts checked in the source"). An `OPTIONS` answer proves that c-icap runs, not that its engine scans; the canary scan of REQ-017 checks the engine.
- REQ-008: The client keeps the `Preview`, `ISTag`, `Options-TTL` and `Max-Connections` values of the last successful `OPTIONS` response and uses them for the following scans. A scan is sent only after a probe with an infected canary (REQ-017), so these values are known by then; when the server announces no `Preview`, the client sends the whole file and still sends `Allow: 204`. `Options-TTL` does not schedule probes, `app.antivirus.probe-interval` does; if `Options-TTL` is shorter than `probe-interval`, the probe logs a WARN naming both values.
- REQ-009: The server-side configuration that prevents unscanned pass-through is a documented contract, committed as the configuration files of the test stack (Task 115.100) and checked by the integration test:
  - c-icap starts only after clamd answers `PING`, and is restarted when clamd was not reachable at its start. Otherwise `virus_scan` answers every request with `204` (clean) for the life of the process, whatever `PassOnError` says.
  - c-icap and clamd share the transport that `clamd_mod` needs: the clamd Unix socket on a shared volume (`zFILDES`), or, over TCP, the c-icap `TmpDir` mounted at the same path in both (`zSCAN`). So c-icap runs next to clamd, not against a remote clamd service.
  - The service path used by the application (default `avscan`) is the alias `virus_scan?allow204=on&sizelimit=off&mode=simple`: `sizelimit=off` scans every size and `mode=simple` sends no data before the verdict. A deployment that uses another path must set `virus_scan.MaxObjectSize` to at least `app.limits.multipart-ceiling` and `virus_scan.SendPercentData` to 0.
  - `virus_scan.ScanFileTypes` covers every format of `app.upload.allowed-formats` and files whose type c-icap does not recognise (catch-all groups `TEXT DATA EXECUTABLE ARCHIVE GRAPHICS STREAM DOCUMENT`); `virus_scan.PassOnError` is off.
  - ClamAV `MaxFileSize` and `MaxScanSize` are at least `app.limits.multipart-ceiling`, and `AlertExceedsMax yes` turns a file over these limits into a detection instead of a silent clean result.
  - If a vendor sends the non-standard `Max-Size` header in `OPTIONS` and its value is below `app.limits.multipart-ceiling`, the application logs an ERROR naming both values; this is a best-effort extra check, not the protection.
- REQ-010: The upload file name never reaches the ICAP request. The synthetic request URL and headers are fixed values; if a later vendor profile needs a name, it is percent-encoded and limited in length.
- REQ-011: Header values received from the ICAP server (signature names, `ISTag`, error text) have control characters removed and are limited to 256 characters before they are logged or put into an exception.
- REQ-012: The response is bounded: ICAP and encapsulated headers at most 16 KB together; the body of a `200` response is read and discarded chunk by chunk without being kept in memory. On timeout or cancellation the connection is closed.
- REQ-013: The ICAP client is non-blocking, built on Reactor Netty (`TcpClient.newConnection()`), which is already on the classpath. No new runtime or test dependency is added.
- REQ-014: `app.antivirus.icap.*` configures host, port (default 1344), service path (default `avscan`), TLS on or off, the name of an SSL bundle for trust material (default the existing `trustStore` bundle, the one the S3 client uses), and the vendor profile (default `c-icap-clamav`), as a `@ConfigurationProperties` record. The existing `app.antivirus.timeout` (connect and probe) and `app.antivirus.scan-timeout` (one scan) apply to both engines. `app.antivirus.host`, `.port` and `.max-stream-size` apply only to `clamd`, and so does the `StreamMaxLength` contract.
- REQ-015: With TLS on, the client checks the server certificate against the configured SSL bundle and checks the host name.
- REQ-016: Each infected verdict log line includes the `ISTag` of the response, so the signature version is known. If `Max-Connections` from `OPTIONS` is below `app.admission.upload.max-concurrent`, the application logs a WARN.
- REQ-017: With `engine=icap`, each pod's startup probe and each periodic re-probe, after a successful `OPTIONS`, also scans the EICAR string (built at runtime, never stored as a literal in the source) with a `RESPMOD` request bounded by `app.antivirus.timeout`. The probe succeeds only if the verdict is infected. A clean verdict means that the ICAP server lets files through without scanning: the application logs an ERROR, sets `televerse.av.available` to 0, and treats every upload scan as a technical failure (REQ-006, `fail-mode`) until a later probe gets an infected canary verdict. The same holds from the start of the pod until the first infected canary verdict: a server that was never verified gives no clean verdict. A technical failure of the canary counts as a failed probe and does not change this state. Known limit, documented for operators: a c-icap that restarts without its engine between two probes gives clean verdicts until each pod's next probe, at most `app.antivirus.probe-interval`; the start order of REQ-009 is the protection against it. With the c-icap profile this limit only concerns files that fit in the preview: for a larger file, a clean verdict that was not preceded by `100 Continue` is a technical failure, because c-icap with its engine always asks for the rest of the file first and c-icap without engine answers `204` right after the preview (Task 160.110). The canary scan is not recorded in the `televerse.av.scan.*` and `televerse.av.infections.total` meters and is not logged as a detected malware. The clamd engine has no canary: its `PING` goes to the scanning engine itself.
- REQ-018: With `engine=clamd`, if `app.antivirus.max-stream-size` is below `app.limits.multipart-ceiling`, the application logs an ERROR at startup naming both values (finding CFG-1 of FEAT feat-1-code-review: the property is read nowhere and its invariant is not enforced). The application still starts, so existing clamd deployments behave as before (ACC-001). The value is not sent to clamd; it documents the `StreamMaxLength` of `clamd.conf`.

### Acceptance Criteria

- [x] ACC-001: With no `app.antivirus.engine` set, every existing test case of `AntivirusServiceTest` keeps its assertions, in `AntivirusServiceTest` or, for the cases that test the clamd protocol, in the new `ClamdScannerTest`; only test setup helpers (for example `props()` and the constructors) change. The clamd path behaves as before.
- [x] ACC-002: Before the refactor, new tests cover the clamd startup probe, the periodic re-probe, and the client rebuild after a failed probe; they pass before and after Phase 110, and again after Phase 130.
- [x] ACC-003: Unit tests of `IcapScanner` against the in-process fake ICAP server (`testutil/FakeIcapServer`) cover: clean (204); clean (200, encapsulated 200, complete body); infected (200 + `X-Infection-Found`, signature name asserted); infected (200 + folded `X-Violations-Found`, signature names asserted); infected (encapsulated 403); infected with an unparsable header (`UNKNOWN`); 200 with truncated chunked body (technical failure); Preview with `100 Continue`; Preview with `0; ieof`; early final response during upload; server without preview; 5xx; malformed status line; oversized headers; connection refused; timeout. The clean, infected, `100 Continue` and `0; ieof` cases replay the responses recorded from the real stack (ACC-016), not responses written by hand.
- [x] ACC-004: Through the upload endpoint, with `engine=icap` and `fail-mode=closed`, an unreachable ICAP server returns `503 ANTIVIRUS_UNAVAILABLE`; with `fail-mode=open`, the upload is accepted and the failure is logged (an ERROR `Antivirus scan failed`, as for clamd: the existing, pinned behaviour; the plan first said WARN).
- [x] ACC-005: A test with an upload file name containing CR, LF and non-ASCII characters shows that the bytes sent to the fake server contain none of them.
- [x] ACC-006: A test with a server header value containing control characters and more than 256 characters shows that the log line and the exception message contain the cleaned, shortened value.
- [x] ACC-007: The integration test runs through the upload endpoint against the committed c-icap + ClamAV stack (Task 115.100), configured per REQ-009. The canonical EICAR file gives `422 INFECTED_FILE` with the signature `Eicar-Test-Signature`; this proves that real signatures are loaded and that c-icap has a working engine (it catches the "c-icap without engine" case of REQ-009). The test marker of the custom signature `Televerse.Test.IcapMarker`, placed at the end of a file of each format in `app.upload.allowed-formats` (PDF, JPEG, PNG, TIFF) and of a file whose type c-icap does not recognise, gives `422 INFECTED_FILE` with the signature `Televerse.Test.IcapMarker.UNOFFICIAL`; this proves that `ScanFileTypes` covers every format. The same marker at the end of a file just below `app.limits.multipart-ceiling` gives the same result; this proves that the whole file is scanned. A clean file of each allowed format is accepted. The EICAR string is built at runtime and no EICAR file is committed. The test skips itself through a JUnit assumption when `ICAP_TEST_ENDPOINT` is not set or not reachable, and the skip shows in the Surefire report, unless ACC-017 applies.
- [x] ACC-008: A test that records the thread names used during a scan and a probe shows that no blocking call of Reactor (`block()`, `blockFirst()`, `blockLast()`, `toIterable()`) runs on a Netty event-loop thread or another non-blocking Reactor thread, and where each step runs. It does not detect blocking JDK I/O on those threads (socket or stream reads, `Thread.sleep`, `Future.get`): that would need an agent such as BlockHound, which ACC-009 excludes, so that part rests on code review.
- [x] ACC-009: After Phase 130, `ProductionClasspathTest` passes, and `mvn dependency:tree` shows no new dependency in any scope.
- [x] ACC-010: Configuration tests show the defaults of `app.antivirus.icap.*`, the startup failure on an unknown `engine` value, and the startup ERROR for a `Max-Size` below the ceiling.
- [x] ACC-011: A test with the fake server over TLS shows that a certificate not trusted by the configured bundle, or with a wrong host name, gives a technical failure.
- [x] ACC-012: A test shows that a new connection is opened for each scan and each probe.
- [x] ACC-013: After Phase 130, the `televerse.av.*` meter names and labels are unchanged (no new tag).
- [x] ACC-014: All clamd-specific text listed in Task 150.100 is updated in French, and the `.en.md` counterparts of FEAT feat-2-docs-en are updated in the same commits, with their source comments unchanged, so the feat-2-docs-en drift check reports nothing.
- [x] ACC-015: `AntivirusService` policy tests use a Mockito mock of `MalwareScanner` (no network): with a `Clean` verdict, an `Infected` verdict, a technical failure, and a scan that exceeds `app.antivirus.scan-timeout` (finding TEST-5 of FEAT feat-1-code-review), for both `fail-mode` values, they assert the result, the exception, the meters and the `televerse.av.available` gauge. The same test cases apply to both engines, since the policy does not depend on the protocol.
- [x] ACC-016: The ICAP exchanges for clean, infected, Preview with `100 Continue` and Preview with `0; ieof` are recorded from the real stack and committed as test fixtures in `src/test/resources/fixtures/icap/`, with a README in French that names the c-icap, c-icap-modules and ClamAV versions and the recording commands. The fake server replays these fixtures.
- [x] ACC-017: With `-Dicap.it.required=true`, the integration test fails instead of skipping when `ICAP_TEST_ENDPOINT` is not set or not reachable. The README "Lancer les tests" section gives the full command: start the stack, wait until it is healthy, run the test.
- [x] ACC-018: A test shows that the infected log line contains the `ISTag` of the response, and that a `Max-Connections` below `app.admission.upload.max-concurrent` or an `Options-TTL` below `probe-interval` gives a WARN.
- [x] ACC-019: A test shows that before the first infected canary a scan is refused without opening a connection (REQ-017), that after a probe it uses the announced `Preview` size, and that for a server that announces no `Preview` it sends the whole file with `Allow: 204`.
- [x] ACC-020: Tests against the fake server show for the canary of REQ-017: an infected canary verdict keeps the gauge at 1 and uploads are scanned; a clean canary verdict gives an ERROR, the gauge at 0, and `503 ANTIVIRUS_UNAVAILABLE` for uploads with `fail-mode=closed` (accepted, with an ERROR logged, with `fail-mode=open`) until a later probe gets an infected verdict; a startup canary without a verdict refuses uploads the same way; the canary changes no `televerse.av.scan.*` or `televerse.av.infections.total` value. Against the real stack (Task 115.120), with clamd stopped before c-icap starts, the probe reports the service as unavailable.
- [x] ACC-021: `UploadControllerTest` shows, for each engine-independent refusal (`InfectedFileException`, and `AntivirusUnavailableException` with `fail-mode=closed`), that the upload gets its error code and that `StorageService` and the image/PDF processing are never called (finding TEST-3 of FEAT feat-1-code-review). The comment of `UploadControllerTest.java:92-94`, which refers to these tests, is then true.
- [x] ACC-022: A configuration test shows the startup ERROR of REQ-018, and that the application still starts.
- [x] ACC-023: Before Phase 110, tests pin down the current antivirus behaviour that the refactor moves or rewires, and each of them is shown to fail when that behaviour is broken on purpose: the values recorded in the `televerse.av.*` meters for clean, infected, failed and disabled scans; the scan timeout with both `fail-mode` values; the availability set by scans; the exact bytes sent to clamd and the merged signatures; the HTTP mapping of `InfectedFileException` and `AntivirusUnavailableException`; the absence of conversion, storage and session changes after a refusal (ACC-021); the defaults and the `application.yml` values of `app.antivirus.*` with the `ANTIVIRUS_HOST` and `ANTIVIRUS_PORT` overrides; the Spring wiring and the scheduling of the re-probe; and the text of the antivirus log lines. They pass before and after Phase 110, and again after Phase 130.
- [x] ACC-024: With two c-icap instances behind one address, one of them without engine, no marked file is accepted over several probe intervals with fail-mode closed (live test of Task 170.100), and the documented bound of the unscanned window matches the code.
- [x] ACC-025: A `200` with an infection header of the profile is infected whatever follows it in the answer (malformed body, early close, extra bytes), with both fail-modes; a `204` with an infection header is infected; an empty scanner result is a technical failure.

### Scope

#### Included

- Tests for the clamd probe and re-probe before the refactor.
- `MalwareScanner` abstraction with `ClamdScanner` (current code moved, no behaviour change) and `IcapScanner`.
- ICAP client: `OPTIONS`, `RESPMOD`, Preview, `Allow: 204`, chunked encoding, `ISTag`, optional TLS.
- Verdict mapping with a vendor profile interface and one profile, `c-icap-clamav`.
- Configuration, startup checks, log cleaning.
- The committed c-icap + ClamAV test stack in `src/test/docker/icap/` with the custom test signature, the fixtures recorded from it, the in-process fake ICAP server, unit tests and the integration test.
- French documentation (README, `docs/api.md` wording, Javadoc, `application.yml` comments) and the CHANGELOG entry, with their English counterparts; the fork-only AGENTS.md update.

#### Explicitly Out Of Scope

- `REQMOD` mode.
- Vendor profiles for commercial ICAP engines (Trend Micro, Symantec, Trellix, Kaspersky, ESET, Fortinet). The profile interface is documented as the extension point.
- squidclamav as a target module.
- Connection pooling.
- Removing the clamd INSTREAM path or the `clamav-client` dependency, and fixing finding R8 for the clamd probe (its library has no socket timeouts).
- Changes to the API contract or error codes. Only the wording of the `INFECTED_FILE` line in `docs/api.md` changes.
- Changes to the production image or deployment manifests (they live in the State's private repository).
- A CI job for the integration test (see Design Notes "Upstream `dockerfile` branch").

### Dependencies

#### Depends On

- An upstream issue announcing the feature (done: republique-et-canton-de-geneve/ge-televerse-back#1) and an answer from upstream.
- The upstream PR targets `opensource` (decided 2026-12-04; CONTRIBUTING.md still says `develop`, which the public repository does not have).
- Findings of FEAT feat-1-code-review that touch `AntivirusService` or `UploadController`.

#### Blocks

- None.

### Design Notes

**Where to cut.** `AntivirusService` keeps the policy (enabled flag, fail-mode, metrics, gauge, scheduling, exceptions). A new `MalwareScanner` interface carries only the protocol: `Mono<ScanVerdict> scan(byte[] bytes, String filename)` and `Mono<ProbeResult> probe()`. `ScanVerdict` is a sealed record hierarchy (`Clean`, `Infected(signatures)`); technical failures are errors in the `Mono`. `ClamdScanner` wraps today's blocking `ClamavClient` on `boundedElastic()`, as now; `IcapScanner` is fully reactive.

**Configuration records.** `engine` is added to `AntivirusProperties`; this changes the record's canonical constructor, so `AntivirusServiceTest.props()` changes (ACC-001 allows this). `app.antivirus.icap.*` is a separate nested record. No timeout is added: the existing `timeout` and `scan-timeout` cover both engines, which keeps one meaning per property.

**Why Reactor Netty and not a library.** There is no maintained Java ICAP client library, and upstream CONTRIBUTING.md asks reviewers to look closely at any added dependency. ICAP is a small text protocol close to HTTP/1.1. The client uses `TcpClient.newConnection()` (no pool). The file is wrapped with `Unpooled.wrappedBuffer` and sent in fixed-size chunks, so the 50 MB upload is not copied. The response decoder is hand-written, with the size limits of REQ-012: Netty's `HttpResponseDecoder` rejects `ICAP/1.0` (it parses the version in strict mode, which accepts only `HTTP/x.y`), and even with that check overridden it frames the body from `Transfer-Encoding` or `Content-Length`, while an ICAP response frames it with the `Encapsulated` offsets (see Design Notes "Facts checked in the source").

**Why the verdict ignores the body.** Comparing the returned body with the sent one would need the whole 50 MB response in memory. The encapsulated HTTP status and the infection headers are enough for c-icap `virus_scan`. A `200` whose chunked body is cut off is the sign of c-icap aborting a "send percent data" response after finding a virus, so it must never count as clean.

**Facts checked in the source** (c-icap 0.5.10, c-icap-modules 0.5.7, ClamAV 1.5.5, Netty 4.2.18, Reactor Netty 1.3.7, on 2026-12-04):
- `virus_scan` defaults: `MaxObjectSize` 5M; `SendPercentData` 0 in the code but 5 in the shipped sample configuration; `PassOnError` off. Infection headers: `X-Infection-Found: Type=0; Resolution=…; Threat=…;` and `X-Violations-Found`. Block answer: encapsulated `HTTP/1.1 403 Forbidden`. `OPTIONS` announces `Preview: 1024` and `Transfer-Preview: *`.
- The stock `virus_scan.conf` defines `avscan` as the alias `virus_scan?allow204=on&sizelimit=off&mode=simple`. With plain `virus_scan` and the size limit on, a `Content-Length` above `MaxObjectSize` is let through without a scan.
- `ScanFileTypes` types a file from its first bytes only (`c-icap.magic`): `PDF` (group DOCUMENT), `JPEG`, `PNG`, `TIFF` (group GRAPHICS, no BigTIFF). Other files fall into the generic groups.
- `clamd_mod` never uses INSTREAM: over TCP it sends `zSCAN <path of the c-icap temporary file>`, over a Unix socket `zFILDES` with the file descriptor. `StreamMaxLength` therefore has no effect on the ICAP path.
- `clamd_mod` registers its engine only if clamd answers `PING` when c-icap starts, and c-icap ignores that failure: it starts, answers `OPTIONS`, and `virus_scan` answers every request with `204` ("Antivirus engine is not available, allow 204").
- clamd opens its sockets only after its signature database is loaded, so a `PING` answer proves the database is ready.
- Netty 4.2.18 (`netty.version` in the POM): `HttpResponseDecoder.createMessage` calls `HttpVersion.valueOf(initialLine[0], true)`; strict mode accepts only `HTTP/` with one-digit versions, so `ICAP/1.0` is an invalid message. The public non-strict `HttpVersion.valueOf(String)` accepts `ICAP/1.0` and can parse the status line.
- Reactor Netty 1.3.7 (Reactor BOM 2025.0.7, from Spring Boot 4.1.1): `TcpClient` uses by default Netty's asynchronous DNS resolver (`TcpResources.getOrCreateDefaultResolver`, `NameResolverProvider`), with a cache TTL between 0 and `Integer.MAX_VALUE` seconds, so the record TTL is honoured, and no negative cache. It does not use the JVM resolver or `networkaddress.cache.ttl`.
- ClamAV matches EICAR only at offset 0 (followed only by whitespace) or as an extracted member (ZIP entry, PDF stream, compressed or not); EICAR after other bytes, as in a JPEG trailer, is not detected. A custom `.ndb` signature in the database directory is loaded, and its name gets the suffix `.UNOFFICIAL`.

**Confirmed on the test stack** (Task 115.120, 2026-12-04, `src/test/docker/icap/`):
- Through `avscan`: the EICAR file gives `200` with `Threat=Eicar-Test-Signature`; the marker at the end of PDF, JPEG, PNG and TIFF files, of a file of unknown type and of a 49 MB file gives `200` with `Threat=Televerse.Test.IcapMarker.UNOFFICIAL`; the same files without marker give `204`. The infected answer has `X-Infection-Found`, a folded `X-Violations-Found` (continuation lines start with a tab), an encapsulated `HTTP/1.0 403 Forbidden` and a chunked HTML block page whose chunk ends with two NUL bytes, then `0\r\n\r\n`.
- c-icap started while clamd is down answers `OPTIONS` with `200` and every scan, EICAR included, with `204`; it stays so after clamd comes back, until c-icap is restarted. Its `ISTag` then differs from the normal one. The compose start order prevents it.
- clamd stopped while c-icap runs: `500 Server error` with `Connection: close` (c-icap-client prints nothing for it, the bytes show it); `OPTIONS` still answers `200`; c-icap recovers by itself when clamd is back.
- clamd opens its socket after loading its signatures; the stack is healthy about 20 s after start.
- On a host with the Ubuntu package `clamav-daemon` (installed, even if stopped) and rootless Docker, the host's AppArmor profile `/usr/sbin/clamd` attaches to the clamd of the container by path: it refuses any socket under `/run` except `/run/clamav/clamd.ctl`, and refuses the descriptor passed by `clamd_mod` ("disconnected path"). The stack uses `/run/clamav/clamd.ctl` and starts a copy of clamd from `/usr/local/sbin`, which the profile does not match; nothing changes on the host.

**Pass-through is the real risk.** c-icap `virus_scan` passes a file through without scanning it when the file is larger than `MaxObjectSize` (with the size limit on), when its type is not in `ScanFileTypes`, on an engine error with `PassOnError` on, or when it has no engine at all. The response then looks clean. This is the ICAP equivalent of the `StreamMaxLength` contract documented for clamd. RFC 3507 has no `OPTIONS` header for the maximum size, so the client cannot check it in general; the protection is the configuration contract of REQ-009 plus the integration test of ACC-007 (EICAR file, custom marker in every format and at the end of a file near the ceiling).

**c-icap without engine.** The case "clamd was down when c-icap started" is the most dangerous: every upload is accepted as clean, and the `OPTIONS` probe of REQ-007 still reports the service as available. REQ-009 prevents it on the server side (start order, restart). On the client side, the canary scan of REQ-017 detects it: every probe also scans the EICAR string and expects an infected verdict. Without that verdict the service is unavailable, so `fail-mode` decides, instead of every upload passing as clean. It costs one small scan per pod per `probe-interval` (default 30 s) and an infection log line on the ICAP server each time; operators must not alert on these lines (Impact in the PR).

**Integration test without a new dependency.** Testcontainers and failsafe are not in the POM. The integration test is a Spring-context `*Test` class run by Surefire, like `DocumentControllerTest`. It reads `ICAP_TEST_ENDPOINT` and skips through a JUnit assumption when the variable is unset or the endpoint does not accept a TCP connection, like `NativeProbes`. A skipped run proves nothing, and the repository has no CI, so `-Dicap.it.required=true` turns the skip into a failure for a deliberate run (ACC-017).

**The test stack is committed, not only described.** Without committed configuration files, nothing checks the REQ-009 contract and the integration test cannot be repeated. The stack lives in `src/test/docker/icap/`. It is test material, so it does not conflict with the dev-only `Dockerfile` at the root. It goes into the upstream PR (Task 150.130) and is removed from it later if upstream asks. It contains:
- a compose file with two containers, `clamd` and `c-icap`, that share a volume for the clamd Unix socket `/run/clamav/clamd.ctl` (the Debian default path, also the default of `clamd_mod`, and the only path the host AppArmor profile described above allows; socket mode 666); c-icap uses `zFILDES` over that socket, so no temporary-file path has to match between the containers;
- `clamd`: the full `clamav/clamav` image (signatures included) pinned by digest, with freshclam disabled, so the signature version is reproducible and no network is needed; `clamd.conf` per REQ-009; the custom test signature;
- `c-icap`: a Dockerfile on `debian:trixie-slim` pinned by digest, with `c-icap`, `libc-icap-mod-virus-scan` and `socat` (for the recordings) installed from `snapshot.debian.org` at a fixed date (`20261201T000000Z`) (a plain `apt-get install c-icap=<version>` breaks when Debian replaces the version); `c-icap.conf` and `virus_scan.conf` per REQ-009;
- health checks: `clamd` is healthy when it answers `PING`; `c-icap` depends on `clamd` with `condition: service_healthy` (start order of REQ-009) and is healthy when `c-icap-client` (same package) gets an `OPTIONS` answer.

**Custom test signature.** The rule `Televerse.Test.IcapMarker:0:*:<hex of GE-TELEVERSE-ICAP-TEST-MARKER-7f3c9a2e5b1d4068>` in a `.ndb` file of the database directory matches the marker anywhere in a file. It was checked with ClamAV 1.5.5 at the end of PDF, JPEG, PNG and TIFF files and in a compressed PDF stream; a clean PDF stayed clean. The marker is a fixed value, recorded in Task 115.100: the `.ndb` file holds only hex, so local antivirus software does not quarantine the repository, and a long ASCII marker with a random 64-bit part cannot match a real upload. EICAR stays as one test case, to show that the real signatures are loaded.

**Upstream `dockerfile` branch.** Upstream branch `dockerfile` (commit 1f24d29) adds only `.github/workflows/docker-publish.yml`, which builds the jar with `-DskipTests` and publishes the dev image to GHCR. Its `Dockerfile` is the same as the root one: an application image without ClamAV. It does not help this test stack, because the integration test runs the application in-process. It is the first CI in the upstream repository: if it lands, a later job could start `src/test/docker/icap/` and run the tests with `-Dicap.it.required=true`. This is a proposal for upstream, not part of this FEAT.

**Two levels of test doubles.** `AntivirusService` tests mock the `MalwareScanner` interface with Mockito (ACC-015): they test the policy and need no protocol. `IcapScanner` tests run against `FakeIcapServer`, an in-process server on Reactor Netty `TcpServer` (already on the classpath), because a Mockito mock cannot test encoding, chunking, Preview or timeouts. Each test gives the fake a script (responses, delays, closing the connection early); the fake records the bytes it receives (ACC-005) and counts connections (ACC-012). For TLS (ACC-011) the test generates its key material at run time with the JDK `keytool` (one certificate with `san=dns:localhost`, one with a wrong name), so no private key is committed and no certificate expires in the repository. Netty's `SelfSignedCertificate` is not used: it works without BouncyCastle on JDK 21, but it is deprecated in favour of netty-pkitesting, which would be a new dependency. The test uses its own SSL bundle, because Surefire already sets a JVM-wide `javax.net.ssl.trustStore` that the default `truststore` bundle reads.

**Fixtures recorded from the real stack.** If the same person writes the client and the fake server, a wrong reading of RFC 3507 is in both and the tests still pass. The main fake responses are therefore recorded from the real c-icap stack and replayed (ACC-016). The requests are sent with `c-icap-client` (with and without preview) through a `socat` relay that writes both directions to files; the client of Phase 120 can later be checked against the same recordings. Hand-written responses remain only for the cases the real server does not produce on demand (truncated body, malformed status line, oversized headers, 5xx). The fixtures get their own French README in `src/test/resources/fixtures/icap/`, separate from the translated `src/test/resources/fixtures/README.md`.

**Metrics.** No tag is added to the existing `televerse.av.*` meters, so existing Prometheus series and dashboards are unchanged. The engine in use is logged at startup.

**Impact to report in the PR** (CONTRIBUTING.md asks for it): new keys `app.antivirus.engine` and `app.antivirus.icap.*`, their environment variables (`ANTIVIRUS_ENGINE`, `ANTIVIRUS_ICAP_HOST`, `ANTIVIRUS_ICAP_PORT`, `ANTIVIRUS_ICAP_SERVICE`, `ANTIVIRUS_ICAP_TLS`), no metric change, no API change, and the server-side contract of REQ-009 for whoever runs the c-icap service, including that c-icap runs next to clamd (shared socket) and starts after it, and that each pod sends one EICAR canary scan per `probe-interval`, which the ICAP server logs as an infection.

### Related Decisions

- FEAT feat-2-docs-en: its English files are updated by Task 150.120, in the same commits as the French changes (feat-2-docs-en Design Notes "Drift").
- The c-icap + ClamAV test stack is committed in `src/test/docker/icap/` and goes into the upstream PR (Decisions Made, 2026-12-04).
- Canary probe with EICAR, one scan per pod per `probe-interval` (REQ-017, Decisions Made, 2026-12-04).

### Task List

#### Phase 100: Upstream alignment and facts

- [x] Task 100.100: Open an issue on the upstream repository announcing the ICAP feature (EN, with an automatic FR translation): republique-et-canton-de-geneve/ge-televerse-back#1.
- [x] Task 100.110: Confirm the PR target branch (`develop` per CONTRIBUTING.md, or `opensource`). Decided by the user on 2026-12-04: `opensource`.
- [x] Task 100.120: Pick up relevant findings from FEAT feat-1-code-review (dfch/ge-televerse-back#10): R8 the probe timeout does not interrupt a hung ping and clamav-client sets no socket timeouts (the ICAP probe must set connect and read timeouts and really abort); CFG-1 `max-stream-size` is dead code and the ceiling invariant is unenforced (REQ-009 adds the real check); TEST-3 no test proves an infected/unscanned file never reaches storage; TEST-5 the scan-timeout fail-mode branch is untested (cover both for the ICAP engine). Done: R8 in REQ-007, CFG-1 in REQ-018 and ACC-022, TEST-3 in ACC-021, TEST-5 in ACC-015. R8 stays open for the clamd probe, whose library has no socket timeouts; this FEAT does not change the clamd path.
- [x] Task 100.130: Check against the c-icap and c-icap-modules documentation and source of the target version: the `virus_scan` defaults of `MaxObjectSize`, `ScanFileTypes`, `SendPercentData` and `PassOnError`; the infection headers sent (`X-Infection-Found`, `X-Violations-Found`, `X-Virus-ID`); the ICAP and encapsulated statuses used to block. Update REQ-004, REQ-005 and REQ-009 if they differ. Done in the source during the refinement of 2026-12-04 (Design Notes "Facts checked in the source"); the behaviour is confirmed on the running stack in Task 115.120.
- [x] Task 100.140: Check whether Reactor Netty's DNS resolver honours the record TTL by default, and whether Netty's HTTP decoder accepts `ICAP/1.0`. Done in the source: the TTL is honoured; the decoder rejects `ICAP/1.0`, so the decoder is hand-written (Design Notes).
- [x] Task 100.150: Decide whether the re-probe also scans EICAR as a canary (Design Notes "c-icap without engine"). Decided yes by the user on 2026-12-04: REQ-017 and ACC-020; upstream is told through the PR impact list.
- [x] Task 100.160: Install the build and test tools on the dev workstation: Maven 3.9+ and the JDK 21 from the distribution packages, with `JAVA_HOME` of the JDK 21 in `~/.mavenrc` so that only Maven runs on Java 21 (the POM targets 21; nxt has only Java 25). The owner runs `bin/100-160-00-install-build-tools.sh` (sudo); `bin/100-160-01-verify-build-tools.sh` (no sudo) checks Maven >= 3.9 on Java 21, `gs` and Docker.

#### Phase 105: Safety net for the refactor

- [x] Task 105.100: Add tests for the clamd startup probe, the periodic re-probe and the client rebuild after a failed probe (ACC-002).

- [x] Task 105.110: Pin down in `AntivirusServiceTest`: meter names, tags and recorded values for clean, infected, failed and disabled scans; infected blocked with `fail-mode=open`; the scan timeout with both `fail-mode` values (finding TEST-5); the availability set by infected and failed scans; the exact bytes sent to clamd; the merging of signatures (ACC-023).
- [x] Task 105.120: Pin down the HTTP mapping of the two antivirus exceptions in `GlobalExceptionHandlerTest` (status, error code, message, `Retry-After`, no signature or file name for the client), and the refusals in `UploadControllerTest` (infected image, infected PDF, antivirus unavailable: no conversion, no storage, no session change, no raw-bytes metric) (ACC-021, ACC-023).
- [x] Task 105.130: Pin down the configuration in `AntivirusPropertiesTest` (record defaults, `application.yml` values, environment overrides) and the Spring wiring in `AntivirusWiringTest` (bean with clamd settings, startup probe, re-probe scheduled with a fixed delay of `probe-interval`) (ACC-023).
- [x] Task 105.140: Pin down the text of the antivirus log lines (ready, disabled, malware detected, scan failed, unreachable, probe timeout, client rebuilt) with a log appender (ACC-023).

#### Phase 110: Scanner abstraction (no behaviour change)

- [x] Task 110.100: Introduce `MalwareScanner`, `ScanVerdict` and `ProbeResult`.
- [x] Task 110.110: Move the clamd protocol code into `ClamdScanner`; `AntivirusService` keeps policy, metrics and scheduling.
- [x] Task 110.120: Add `app.antivirus.engine` (default `clamd`, unknown value fails startup) and select the scanner bean from it.
- [x] Task 110.125: Change the package-private test constructor of `AntivirusService` to take a `MalwareScanner` instead of a `ClamavClient`; move the test cases of the clamd protocol to a `ClamdScannerTest` that keeps the `ClamavClient` mock. Done differently: the existing `AntivirusServiceTest` cases now build the service with a `ClamdScanner` around the `ClamavClient` mock, so they keep testing policy and protocol together with unchanged assertions; the new `ClamdScannerTest` tests the protocol alone.
- [x] Task 110.130: Adapt the setup helpers of `AntivirusServiceTest` and run the full suite; same test cases, same assertions, across `AntivirusServiceTest` and `ClamdScannerTest` (ACC-001).

#### Phase 115: Test stack and recorded exchanges

- [x] Task 115.100: Commit the c-icap + ClamAV test stack in `src/test/docker/icap/` per REQ-009 and Design Notes "The test stack is committed" and "Custom test signature": compose file, shared socket volume, c-icap Dockerfile from `snapshot.debian.org`, `c-icap.conf`, `virus_scan.conf`, `clamd.conf` with `AlertExceedsMax yes`, the `.ndb` signature with the marker value, images pinned by digest, health checks and start order. Describe how to start it in the README.
- [x] Task 115.110: Record the ICAP exchanges of ACC-016 from the stack with `c-icap-client` through a `socat` relay, and commit them as fixtures with their French README.
- [x] Task 115.120: Confirm on the running stack: EICAR and the marker in every format are detected through `avscan`; with clamd stopped before c-icap starts, c-icap answers `OPTIONS` and `204` (this setup is kept as a documented command, so that ACC-020 can be checked against it once the client exists); the start order of the compose file prevents it. Update REQ-009 and the Design Notes if the behaviour differs.

#### Phase 120: ICAP client

- [x] Task 120.100: Add the `app.antivirus.icap.*` record with defaults.
- [x] Task 120.110: Implement the request encoder: request line, `Host`, `Allow: 204`, `Preview`, synthetic encapsulated headers, `Encapsulated` offsets, chunked body from a wrapped buffer.
- [x] Task 120.120: Implement the hand-written response decoder (status line through `HttpVersion.valueOf(String)` or own parsing) with folded headers, the size limits and body discarding of REQ-012, and detection of a missing terminating chunk.
- [x] Task 120.130: Implement `OPTIONS` and keep its values for the following scans (REQ-008).
- [x] Task 120.140: Implement `RESPMOD` with Preview, `0; ieof`, `100 Continue`, `204`, and early final responses.
- [x] Task 120.150: Implement the vendor profile interface and the `c-icap-clamav` profile, with the verdict rules of REQ-004 and the header parsing of REQ-005.
- [x] Task 120.160: Add TLS with the SSL bundle and host name check. Implemented (`IcapScanner.sslContext`, endpoint identification `HTTPS`); not tested yet: ACC-011 is tested with the fake server in Task 140.100.
- [x] Task 120.170: Close the connection on timeout and cancellation.

#### Phase 130: Integration in the service

- [x] Task 130.100: Wire `IcapScanner` into `AntivirusService`: fail-mode, metrics, gauge, re-probe. Add the value `ICAP` to `AntivirusProperties.Engine` and its case to `AntivirusConfiguration` (Phase 110 added only `CLAMD`, so `icap` still fails startup).
- [x] Task 130.110: Add the best-effort `Max-Size` check, the `Max-Connections` WARN and the `Options-TTL` WARN.
- [x] Task 130.120: Clean server header values before logging (REQ-011) and log `ISTag` with infected verdicts.
- [x] Task 130.130: Log the engine in use at startup.
- [x] Task 130.135: Add the startup ERROR of REQ-018 for `max-stream-size` below the ceiling with `engine=clamd`.
- [x] Task 130.140: Add the canary scan of REQ-017 to the ICAP probe, the "not scanning" state in `AntivirusService` that turns upload scans into technical failures, and keep the canary out of the scan meters and the malware log.

#### Phase 140: Tests

- [x] Task 140.100: `testutil/FakeIcapServer` on Reactor Netty `TcpServer` (scripted responses and delays, replay of the fixtures of Task 115.110, record of received bytes, connection count, TLS with key material generated by `keytool` at test time) and unit tests for every case in ACC-003, plus ACC-005, ACC-006, ACC-011, ACC-012, ACC-018 and ACC-019.
- [x] Task 140.105: `AntivirusService` policy tests with a mocked `MalwareScanner` (ACC-015).
- [x] Task 140.110: Thread-name test for the event loop (ACC-008).
- [x] Task 140.120: Configuration tests (ACC-010, ACC-022) and meter check (ACC-013).
- [x] Task 140.125: Controller tests of ACC-021 (no storage and no processing after a refusal). Done early in Task 105.120.
- [x] Task 140.140: Integration test of ACC-007.
- [x] Task 140.145: Add the `icap.it.required` switch (ACC-017) and run the integration test with it against the stack; check in the Surefire report that it ran.
- [x] Task 140.150: Endpoint test of ACC-004 with `engine=icap` and an unreachable ICAP server, for both `fail-mode` values.
- [x] Task 140.155: Canary tests of ACC-020 against the fake server, and the check against the real stack with clamd stopped before c-icap starts.
- [x] Task 140.160: Run the whole suite again and check ACC-002, ACC-009 (`ProductionClasspathTest`, `mvn dependency:tree`) and ACC-013 after Phase 130.

#### Phase 150: Documentation and PR

- [x] Task 150.100: Update in French: README lines that name clamd or ClamAV only (introduction, architecture diagram, Antivirus section, stack table, upload error table, configuration table with the new environment variables, metrics, "Lancer les tests" with `ICAP_TEST_ENDPOINT` and `-Dicap.it.required`); the README paragraph "Tester avec EICAR", corrected per Design Notes "Facts checked in the source" (EICAR is found at offset 0 or as an extracted member, also in a compressed PDF stream, but not after other bytes); the `INFECTED_FILE` line of `docs/api.md`; the Javadoc of `AntivirusService`, `AntivirusProperties`, `InfectedFileException` and `AntivirusUnavailableException`; the gauge description; the `app.antivirus` comments of `application.yml`, including the dev profile.
- [x] Task 150.110: Add the CHANGELOG `[Non publié]` entry under `Ajouté`.
- [x] Task 150.120: Update the `.en.md` counterparts in the same commits as the French changes of Task 150.100 and Task 150.110; keep their source comments unchanged (they name upstream commits only), and run the feat-2-docs-en drift check before merging. FEAT feat-2-docs-en is in review and lands before this code, so this task always applies.
- [x] Task 150.130: Open the upstream PR against `opensource`, from a branch based on `upstream/opensource`, including `.specmgr/feat/feat-1-icap-antivirus/` with only two scripts of its `bin/` folder, `100-160-01-verify-build-tools.sh` and `160-110-00-icap-raw-client.py` (Decisions Made, 2026-12-04 21:01 and 2026-12-12 07:40) so upstream can see the plan (remove it later if upstream asks) and `src/test/docker/icap/` (both removed later if upstream asks), and without `AGENTS.md`, the `.en.md` files and the other FEATs, which stay in the fork. The PR description lists the impact items of the Design Notes.
- [x] Task 150.140: Update AGENTS.md (fork only, English, not in the upstream PR): the integration test in "Tests" with `ICAP_TEST_ENDPOINT` and `-Dicap.it.required`; the `max-stream-size` rule in "Runtime and config" marked as clamd-only; `src/test/docker/icap/` as test-only Docker material next to the dev-only `Dockerfile`.

#### Phase 160: Review follow-ups

- [x] Task 160.100: Record a no-engine exchange with a file larger than the preview (`no-engine-infected-continue`, review item I2): extend `record-fixtures.sh` and the fixtures README, keep the other recordings unchanged. State what c-icap without engine answers: `204` right after the preview, or `100 Continue` first. Result: `204 Unmodified` right after the preview, no `100 Continue`.
- [x] Task 160.110: If Task 160.100 shows a `204` with no `100 Continue` before it, and the real stack with its engine never answers so for a scanned file larger than the preview (every allowed format and an unrecognised type), make that answer a technical failure for the `c-icap-clamav` profile, with fake-server tests on the recording and a live test. If the recording does not show it, change no code and record the result here. Result: both conditions hold, the rule is implemented (update of 2026-12-05). The status sequences were read with `bin/160-110-00-icap-raw-client.py`, which prints every ICAP status line that `c-icap-client` hides.
- [x] Task 160.120: Check the request encoder against the recorded `c-icap-client` requests (review item I4): same framing of the preview, the chunks, `0; ieof` and the final chunk for the same input. Split the recorded responses in `FakeIcapServer` without the application's parser.
- [x] Task 160.130: Tests for the untested rejection branches of `IcapResponseParser` and `CIcapClamavProfile` (review item G6); each must give a technical failure or `UNKNOWN`, never a clean verdict.
- [x] Task 160.140: Remove the duplicated test helpers (review item S4) and the full-buffer copy in `IcapResponseParser.readHead` (review item S5).
- [x] Task 160.150: `ClamdScanner.probe()` no longer blocks its subscriber's thread (review item S7); the pinned clamd tests and log lines stay unchanged (ACC-001, ACC-002, ACC-023).
- [x] Task 160.160: Full suite with the stack and `-Dicap.it.required=true`, then stop the stack.

#### Phase 170: Second review follow-ups

- [x] Task 170.100: Regression tests first, from the reproductions in `repro/review-2/` (findings R2-1, R2-2, R2-4, R2-5, R2-6 of the update of 2026-12-10 08:30): each test fails on commit 4d1211a and passes after its fix. R2-1 as a live test with the two instances of the stack behind one address (a relay in the test that sends each connection to the instance with or without engine): no marked file is accepted over several probe intervals, with fail-mode closed. R2-2 and R2-4 with `FakeIcapServer`, R2-5 with a mock `MalwareScanner`, R2-6 as a configuration test.
- [x] Task 170.110: R2-1, replicated c-icap: for the `c-icap-clamav` profile, a clean answer that carries the `ISTag` of a c-icap without engine (`CI0001-1B2M2Y8AsgTpgAmY7PhCfgAA`, base64 of the MD5 of an empty version string) is a technical failure and sets NOT_SCANNING (decision of 2026-12-10 08:55; the single reference `ISTag` first planned here is dropped, see the update of 2026-12-10 08:45). Correct the stated bound of the unscanned window everywhere it is written (README.md, SECURITY.md, AGENTS.md, `application.yml`, the Javadoc of `IcapScanner`, `src/test/docker/icap/README.md`, the CHANGELOG): with one instance behind the address it is up to `probe-interval` plus the probe duration (at most two times `app.antivirus.timeout`); with several instances, an instance without engine is refused by its `ISTag` and taken out of rotation by the canary healthcheck (R2-3); other ways in which a c-icap does not scan are not detected by the `ISTag`.
- [x] Task 170.120: R2-2: decide "infected" as soon as the ICAP head is parsed and an infection header of the profile is present, and keep that verdict through a later parse error or end of stream; stop parsing after the first final response, so that bytes after it cannot turn it into a failure. REQ-005 ("regardless of fail-mode") then holds.
- [x] Task 170.130: R2-3: the healthcheck of the c-icap services in `compose.yaml` scans the canary (built at run time, no EICAR literal) through `c-icap-client` on `avscan` and requires an infection; `src/test/docker/icap/README.md` documents it as the readiness and liveness probe that implements the restart rule of REQ-009, and says that `depends_on` covers only the first start.
- [x] Task 170.140: R2-4: `IcapVerdicts` checks the infection headers of the profile before the `204` shortcut.
- [x] Task 170.150: R2-5: `AntivirusService.scan` turns an empty result of the scanner into a technical failure (`switchIfEmpty`), decided by the fail-mode like any other failure.
- [x] Task 170.160: R2-6: an IPv6 literal in `app.antivirus.icap.host` is rejected without brackets, or bracketed for the request line and the `Host` header; a test for both forms.
- [x] Task 170.170: R2-7: a test for the "clean without `100 Continue`" rule with a clean `200` (not only `204`); state in ACC-008 and in the test what the thread-name test detects (Reactor blocking calls on event-loop threads) and what it does not (blocking JDK I/O); fix the stale Javadoc of `IcapRecordedRequestTest`. No new test dependency (ACC-009).
- [x] Task 170.180: Documentation: README, SECURITY and the test-stack README in French with their `.en.md` translations in the same commits (feat-2-docs-en rules), CHANGELOG under `[Non publié]` (Corrigé, Sécurité).
- [x] Task 170.190: Full suite with the stack and `-Dicap.it.required=true`, the reproductions of `repro/review-2/` run again (`ReplicaProbe`: no marked file accepted), then stop the stack.

## Progress

### Current Status

**As of 2026-12-10**: In progress. Phases 100 to 140, 160 and 170 and the documentation of Phase 150 done; ACC-001 to ACC-025 met. Phase 170 (updates of 2026-12-10 08:45 and 08:58) fixed the seven findings of the second review: R2-1 by refusing a clean answer that carries the `ISTag` of a c-icap without engine (decision of 2026-12-10 08:55) and by the canary healthcheck of the test stack, R2-2 to R2-7 as planned; each regression test failed before its fix. Review findings fixed (updates of 2026-12-04 21:03 and 21:16, and Phase 160 on 2026-12-05). Known limit, documented: a c-icap without engine is refused by its `ISTag`; a server that stops scanning in another way is seen only at the next canary probe, with one instance behind the address after at most `probe-interval` plus the probe duration (at most two times `app.antivirus.timeout`) and only for files that fit in the ICAP preview (1 024 bytes); with several instances that bound does not hold, and the canary healthcheck of the server is the protection. Open: Task 150.130, upstream part only (the fork PR is dfch/ge-televerse-back#14; the upstream PR only on the user's request). Since 2026-12-05: the work moved to a second workstation, where the build and the full suite with the stack pass again; an architecture description of the backend and of this feature, written against the architecture requirements of SpecMgr (TXT d08f245d), is in `arch/` with 14 proposed decisions (`docs/dec/`) and 24 svg documents (`docs/svg/`), not committed; a second critical review of the ICAP implementation found seven issues (R2-1 to R2-7). Full suite with the stack and `-Dicap.it.required=true`: 722 tests, 0 failures, 0 skipped. Planned and refined twice on 2026-12-04 (test strategy, then findings checked against the c-icap, c-icap-modules and ClamAV source and a real ClamAV scan); canary probe decided (REQ-017). Announced upstream in republique-et-canton-de-geneve/ge-televerse-back#1; fork tracking in dfch/ge-televerse-back#3, closed after #14 was merged.

### Blockers

- None.

### Updates

<!-- Newest entry first -- prepend new entries directly below this comment. -->

#### 2026-12-13 19:43:00.000Z - Upstream PR opened (Task 150.130 done)

The user opened republique-et-canton-de-geneve/ge-televerse-back#2 on 2026-12-13 at 19:34Z: `feat(antivirus): moteur ICAP (RFC 3507) au choix de clamd`, from `dfch/ge-televerse-back:feat-1-icap-antivirus-upstream` (4 commits, head `66ee8ae`) into `opensource`, closing republique-et-canton-de-geneve/ge-televerse-back#1. 172 files; mergeable without conflicts; GE runs no checks on pull requests. The first description also held the review notes of TXT 770da94e; at 19:38Z it was replaced through the REST API (`gh pr edit` failed on the retired Projects (classic) query) with the French and English body sections only, and at 19:41Z the user deleted the first revision from the edit history. No review or comment yet.

#### 2026-12-13 13:47:00.000Z - Six errors of the C4 model fixed

Fixed in `arch/` here and in commit 4 upstream, after a review of the model against the C4 rules and the code: the originator component no longer writes to Hazelcast (`SessionService` binds one session per origin IP); `seq-icap-scan` splits the PDF before the page ids are reserved, for each page; the uploaded file is written to pod disk above 256 KB and a one-page PDF under 200 KB is stored as received; the bulkhead and Ghostscript process elements of VP04 refer to their VP02 elements instead of repeating them; the context view shows the platform operator; the canary state and the `100 Continue` step state when they apply. Site rebuilt: 16 SVG documents re-imported with the same ids; besides the fixed views, the renderer renumbers its internal ids in every view when the model changes. The gaps of the review (fact or proposal tags, health checks, two relationships, two endpoints, viewpoint of the interfaces view) stay open.

#### 2026-12-13 13:22:00.000Z - Upstream branch without agent or SpecMgr wording

Commits 2 and 4 of `feat-1-icap-antivirus-upstream` rewritten (decision of 2026-12-13 13:22): 19 files reworded, the two fork-only plan decisions on the contributor guide left out, the references to two architecture documents outside the repository removed. The header of `arch/workspace.dsl` now names the architecture requirements TXT d08f245d, here and upstream. Commits 1 and 3 unchanged; lint without findings; site rebuilt, all 24 SVG documents unchanged. A review of the C4 model found 6 errors and 6 gaps (originator component, ICAP scan order, data-protection text of the uploaded file, among others); not fixed yet, waiting for the user.

#### 2026-12-12 18:22:00.000Z - specmgr 0.40.0 reads the French variant

specmgr 0.40.0 has the French heading table, so the limit of the entry of 2026-12-11 05:28 is gone: no `dev` build is needed, and `lint --all` passes on all 45 documents.

#### 2026-12-12 07:40:00.000Z - Two plan scripts added to the upstream branch

Commit 4 (`docs(specmgr)`) of `feat-1-icap-antivirus-upstream` amended: it now holds `bin/100-160-01-verify-build-tools.sh` (without the workstation name) and `bin/160-110-00-icap-raw-client.py` (Decisions Made, 2026-12-12 07:40). In the plan copy of that branch, Task 100.160 and the lint entry no longer link the install script. TXT 770da94e (both languages) updated: commit 4 has 108 files, review point 7 closed. Nothing pushed.

#### 2026-12-11 06:22:00.000Z - Upstream PR text: risks section

TXT 770da94e reviewed against the branch (commit sizes, properties, variables and test counts are correct; commit 4 holds no private finding). Body rewritten in both languages: a "Risks" section with nine risks from the README of the branch and this plan replaces "Known limits"; the server-side contract gets the c-icap restart and `PassOnError off`, which the draft left out. Three review points added. specmgr from `dev` still lints 45 documents without findings; the French variant keeps its 18 heading findings and is not stale.

#### 2026-12-11 05:28:00.000Z - French variant of the upstream PR text

SpecMgr PR dfch/biz.dfch.SpecMgr#299 (French heading table, closes #298) is merged into `dev` (80873b04), not released yet. The French variant of TXT 770da94e is created with specmgr from that `dev` commit (`docs/txt/fr/77/`); `upstream-pr.md` is removed, its text is in the variant. The variant keeps French section headings (user decision), against the SpecMgr rule that free `txt` headings stay as in the source: the drift check therefore reports 18 structural findings for these headings, accepted; the variant is not stale. Until a specmgr release with #299, the published 0.39.0 (used by the MCP) cannot read the French variant, and its `lint --all` fails on that one document; specmgr from `dev` lints all 45 documents without findings.

#### 2026-12-10 16:39:00.000Z - Upstream PR text as TXT 770da94e

The draft of the upstream PR is now the English TXT 770da94e-6531-40c9-8f20-718532343d8d (for the user's review). specmgr 0.39.0 has no French heading table, so the French text that goes to GE stays in `upstream-pr.md` beside this plan until it can be a French variant of that TXT (dfch/biz.dfch.SpecMgr#298, user decision).

#### 2026-12-10 11:56:00.000Z - Upstream PR prepared (Task 150.130)

Branch `feat-1-icap-antivirus-upstream`, local only, built on `upstream/opensource`@ce70536 (GE has two sync commits since our base b9d4b9f). Four commits by area: `feat(antivirus)` code, `test(antivirus)` tests and test stack, `docs(antivirus)` README, SECURITY, CHANGELOG and `docs/api.md`, `docs(specmgr)` this plan, the reproductions and the architecture description with its DECs, SVG documents and requirements TXT (user decisions: plan, reproductions and specmgr artifacts go along, without `bin/`; the architecture is included). Not included: the English versions, AGENTS.md, feat-2, feat-1-code-review, `bin/`, the private threat model. The CHANGELOG has one Ajouté entry instead of the fork's Corrigé and Sécurité entries for code GE never had. The architecture copy describes GE's current code (download name of the final PDF, optional HTTPS). Full suite on the branch with the stack: 727 tests, 0 failures, 0 skipped. No security-sensitive finding in the added lines. PR text drafted in `upstream-pr.md` for the user's review; nothing pushed, no PR opened.

#### 2026-12-10 10:22:00.000Z - Fork issue #3 closed

Fork PR dfch/ge-televerse-back#14 is merged into `fork/main` (merge commit 732a1d7). The fork tracking issue dfch/ge-televerse-back#3 is closed as done, with a comment that links #14, the upstream proposal republique-et-canton-de-geneve/ge-televerse-back#1 and Task 150.130, which tracks the upstream PR.

#### 2026-12-10 10:17:00.000Z - Fork PR #14 into `fork/main`

Task 150.130, fork part: dfch/ge-televerse-back#14 merges `feat-1-icap-antivirus` into `fork/main` with a merge commit, like #12; the branch is kept. Full suite with the stack: 722 tests, 0 failures, 0 skipped. The upstream PR is still open, to be made on the user's request from a branch based on `upstream/opensource`.

#### 2026-12-10 10:05:00.000Z - Reproducible build of the architecture site

`arch/bin/build.sh` now gives the same files on every run when the model does not change: every deployment instance of `workspace.dsl` has a fixed identifier (Structurizr gave unnamed ones a random id on each export), and `arch/bin/adopt_svgs.py` re-imports an image as a specmgr svg document only when its drawing changed (the render time in the Structurizr footer is ignored), so the documents and their `updated` dates stay as they are. Checked with two builds in a row: no change. The site links each image to its specmgr svg document; the separate copies in `arch/static/` are gone.

#### 2026-12-10 09:13:00.000Z - Architecture requirements TXT in the specmgr layout

The architecture requirements of SpecMgr (TXT d08f245d-03d4-4376-9cbd-b00d0dd93ed8), against which the architecture description is written, are moved from the repository root to `docs/txt/en/d0/`, where specmgr 0.39.0 reads them. `specmgr lint --all`: 43 documents without findings. The upstream issue republique-et-canton-de-geneve/ge-televerse-back#1 has no answer yet (last change 2026-12-03).

#### 2026-12-10 09:01:00.000Z - Phase 170 reviewed; architecture brought in line

- The main-code changes of Phase 170 were reviewed by the orchestrating session: the infection header decides the verdict as soon as the ICAP headers are read, the parser stops after the first final answer, the `ISTag` rule of option C applies to upload scans only (the canary keeps its own handling). Accepted edge case: a status other than `200` or `204` that carries an infection header stays a technical failure.
- Independent run without the stack: 722 tests, 0 failures, 0 errors, 20 skipped (the three live classes). The live results were checked in the committed logs of `repro/review-2/`: 722 tests, 0 failures, 0 skipped; the R2-1 live test fails without option C (`r21-live-without-C.log`) and passes with it.
- DEC 8dcb4b20 (ICAP canary) updated with the `ISTag` rule, the corrected limit and the new test, and accepted. All 14 decisions of the architecture description are now accepted; missing input M-05 is resolved.
- Architecture description: threats T01 and T11 updated to the fixed state, the ICAP elements and the `seq-icap-scan` view describe the new rules; the site and the 24 svg documents were rebuilt with the same ids. Structurizr MCP `validate` OK, `specmgr lint --all` 42 documents without findings.

#### 2026-12-10 08:58:00.000Z - Phase 170 done: R2-1 fixed by the `ISTag` of a c-icap without engine

Implemented by the subagent after the decision of 2026-12-10 08:55 (option C). Tasks 170.100, 170.110, 170.170, 170.180 and 170.190 are now done; ACC-024 is met.

- Task 170.110: `IcapVendorProfile.withoutEngine(istag)` (`false` by default: RFC 3507 gives the `ISTag` no meaning); `CIcapClamavProfile.NO_ENGINE_ISTAG = CI0001-1B2M2Y8AsgTpgAmY7PhCfgAA`, with the reason in its Javadoc (MD5 of an empty engine list, computed once at c-icap start). In `IcapScanner`, a clean verdict of an upload scan that carries this `ISTag` is a technical failure (`ICAP status 204 with the ISTag of a server without engine (...)`), sets NOT_SCANNING and logs an ERROR once; an infected verdict stays infected. The rule is checked after the rule of Task 160.110, so a large file keeps its existing message, and not for the canary, whose clean verdict already sets NOT_SCANNING with its own log. Tests: `IcapVerdictsTest.cIcapProfile_knowsTheIstagOfAServerWithoutEngine_fromTheRecordings` (the two no-engine recordings are recognised, the other recordings are not), and in `IcapScannerTest`: the recorded `no-engine-infected-ieof` answer to a 1 024-byte file (failure, NOT_SCANNING, next upload refused without a connection, an infected canary opens scanning again), a hand-written clean `200` under the same `ISTag` with both fail-modes, and an infected answer under that `ISTag` staying infected. The test `clean204_withIeof_fromAServerWithoutEngine_isStillClean_untilTheNextProbe`, which pinned the old limit, is replaced by the first of these. The stated bound is corrected in `README.md`, `SECURITY.md` (with their `.en.md`), `AGENTS.md`, `application.yml` (comment of `probe-interval`), the Javadoc of `IcapScanner`, `src/test/docker/icap/README.md` and the CHANGELOG: a c-icap without engine is refused by its `ISTag` with one or several instances; another way of not scanning is seen at the next probe, with one instance after at most `probe-interval` plus the probe duration (at most two times `app.antivirus.timeout`) and only for files that fit in the preview; with several instances the bound does not hold and the canary healthcheck is the protection.
- Task 170.100: the R2-1 live test `IcapNoEngineLiveTest.twoInstancesBehindOneAddress_oneWithoutEngine_noMarkedFileIsAccepted` is enabled. With `withoutEngine` forced to `false` for one run: 5 marked files accepted in 3 of 12 intervals (failure); with the rule: passes. Both runs are in `repro/review-2/r21-live-without-C.log` and `r21-live-with-C.log`.
- Task 170.170: ACC-008 now states what the thread-name test detects (Reactor's own blocking calls on non-blocking threads, and where each step runs) and what it does not (blocking JDK I/O).
- Task 170.180: CHANGELOG `[Non publié]` Sécurité entry for R2-1, FR and EN. Line 1 of every changed `.en.md` file is unchanged, each French change has its English counterpart, and `lychee --offline --include-fragments` on `README.en.md`, `SECURITY.en.md` and `CHANGELOG.en.md` reports only the accepted error.
- Task 170.190: full suite with the stack and `-Dicap.it.required=true`: 722 tests, 0 failures, 0 errors, 0 skipped; `IcapScannerLiveTest` (5), `IcapNoEngineLiveTest` (3, the R2-1 test included) and `AntivirusUploadIcapTest` (12) ran. Log in `repro/review-2/fulltest-phase170-final.log`. `ReplicaProbe` (seed 42): 0 marked files accepted in 12 intervals (6 refused as infected, 66 as unavailable). With an engine-less instance in rotation, most uploads are refused as unavailable, because each of its answers sets NOT_SCANNING until the next infected canary: fail-closed, and the canary healthcheck takes such an instance out of rotation. `mvn dependency:tree` unchanged (ACC-009). The stack is stopped.

#### 2026-12-10 08:45:00.000Z - Phase 170: R2-2 to R2-7 fixed, R2-1 waits for a decision on the `ISTag` check

Implemented by a subagent. Done: Tasks 170.120 to 170.160; partly done: 170.100, 170.170, 170.180, 170.190; not done: 170.110 (stopped as instructed: the live facts below question its design).

- Task 170.100, regression tests, each run first against the unchanged code of 4d1211a: R2-2 `IcapScannerTest.infectionHeader_thenAnythingElse_isInfected_inBothFailModes` (six answers: over-long chunk, close inside the encapsulated headers, unreadable encapsulated status line, close inside the body, stray CRLF CRLF, other bytes after the answer; five failed with `503` instead of `422`, the close inside the body already gave `422` and stays as coverage); R2-4 `IcapVerdictsTest.noContent_withAnInfectionHeaderOfTheProfile_isInfected` (failed: clean); R2-5 `AntivirusServicePolicyTest.noVerdict_isATechnicalFailure_thatFollowsTheFailMode` (both fail-modes failed: clean, no error meter); R2-6 `IcapPropertiesTest.ipv6Literal_withoutBrackets_isRejected_withBrackets_isAccepted` (failed: `::1` accepted); R2-1 `IcapNoEngineLiveTest.twoInstancesBehindOneAddress_oneWithoutEngine_noMarkedFileIsAccepted` (relay that sends each connection at random to 1344 or 1345, seed 42, twelve probe intervals of six scans, fail-mode closed: 5 marked files accepted in 3 intervals). The R2-1 test is `@Disabled` until Task 170.110 is decided, so that the suite stays green. Also added: parser tests for the one-request mode, `IcapScannerTest.ipv6Literal_inBrackets_reachesTheServer` (fake server on `::1`), `IcapRequestEncoderTest.ipv6Host_keepsItsBrackets_inTheUriAndTheHostHeader`.
- Task 170.110, `ISTag` facts (live stack, and c-icap-modules 0.5.7 source):
  - Every final answer to a `RESPMOD` (`204`, infected `200`, with or without `100 Continue`) carries the `ISTag` of the service, the same as `OPTIONS`.
  - Two c-icap instances with engine on the same clamd (a second container on port 1346): same `ISTag`, `CI0001-HuiinIbXtgsQPs86CEh6KgAA`. Without engine: `CI0001-1B2M2Y8AsgTpgAmY7PhCfgAA`, also for the c-icap of port 1344 restarted while clamd did not answer.
  - Derivation: `virus_scan` sets the `ISTag` to `CI0001-` plus the base64 MD5 of the signature strings of its engines; `clamd_mod` builds its string from `VERSION` as `-000-<ClamAV version digits>-<level><daily version>`, here `-000-155-028196` (its MD5 gives the tag above). `clamd_mod` computes it once, in `clamd_post_init`, when c-icap starts; no code computes it again.
  - clamd `RELOAD` after adding a `.ndb` signature: the new signature is detected at once, the `ISTag` does not change. A freshclam update of the daily database changes the `VERSION` of clamd but, by the source, not the `ISTag` of a running c-icap; a c-icap started after the update gets a new `ISTag` (not reproduced live: the offline stack has no newer daily database).
  - Effect on the planned design (a clean answer whose `ISTag` differs from that of the last infected canary is a technical failure): a signature reload costs nothing, and one instance or replicas with the same signature version cost nothing. But replicas that each run their own clamd with freshclam (REQ-009 puts c-icap next to its clamd) keep different `ISTag`s for as long as they run if their c-icap started at different daily versions. With one reference `ISTag`, the clean answers of every replica whose `ISTag` differs are technical failures (`503` with fail-mode closed), and the reference moves with each canary: a lasting partial outage in the replicated deployment that R2-1 is about. The design stays fail-closed, so this is an availability question for the user. Options: (A) the planned single reference, with this cost, or with replicas required to share one signature version (signatures in the image, or every c-icap restarted after an update); (B) a set of `ISTag`s confirmed by an infected canary: an unknown `ISTag` is a technical failure, and a new healthy replica is accepted once a canary reaches it (a canary on a mismatch would shorten that); (C) refuse only the `ISTag` of a c-icap with no engine (MD5 of nothing): no availability cost, but specific to c-icap and blind to other ways of not scanning. The correction of the stated bound of the window is left with this task, because the chosen check changes the bound.
- Task 170.120 (R2-2): `IcapResponseParser.forOneRequest(decided)` stops at the first final answer and ignores the bytes after it; when the ICAP headers of a final answer satisfy `decided`, the answer is given at once (no encapsulated status, `bodyComplete=false`). `IcapScanner` passes "an infection header of the profile is present" for `RESPMOD` and nothing for `OPTIONS`. The default parser still reads several answers per connection (the recorded fixtures need it).
- Task 170.130 (R2-3): the c-icap services of `compose.yaml` share one healthcheck (YAML anchor) that decodes the canary from its base64 form, scans it with `c-icap-client` on `avscan` and requires `X-Infection-Found`. Checked: the instance with engine is `healthy`, the no-engine instance `unhealthy`, and the c-icap of port 1344 restarted while clamd was stopped becomes `unhealthy` and stays so after clamd is back. `docker compose --profile no-engine up -d --wait` now fails on the unhealthy service (the containers run), so the stack README, `README.md` and `README.en.md` start the stack with `--wait` and the no-engine service without it; `record-fixtures.sh` waits for an `OPTIONS` answer instead of `--wait` for its no-engine c-icap (run once to check it, then the committed fixtures restored). The stack README documents the probe as the readiness and liveness probe of REQ-009 and says that `depends_on` covers only the first start.
- Task 170.140 (R2-4): `IcapVerdicts` checks the infection headers for `200` and `204` before the `204` shortcut; another status stays a technical failure.
- Task 170.150 (R2-5): `AntivirusService.scan` turns an empty scanner result into a technical failure (`the malware scanner returned no verdict`), with the error meter, the log line and the fail-mode; the `MalwareScanner` Javadoc says so.
- Task 170.160 (R2-6): `IcapProperties` rejects an IPv6 address without brackets (`app.antivirus.icap.host: an IPv6 address must be written in brackets, for example [::1]: ...`) and accepts `[...]` with hexadecimal digits, colons and dots; a host with a port or other bracketed text is rejected as before. Rejecting was chosen over adding brackets: one written form, the same as in a URI. `application.yml` and the README table say so.
- Task 170.170 (R2-7): `IcapScannerTest.clean200_rightAfterThePreview_withoutContinue_isATechnicalFailure_forCIcap`; the Javadoc of `AntivirusThreadsTest` states that it detects Reactor's own blocking calls on non-blocking threads, not blocking JDK I/O; the Javadoc of `IcapRecordedRequestTest` is corrected (the announced `Preview` is the same as `c-icap-client`'s). Not done: the wording of ACC-008, which this subagent was told not to edit.
- Task 170.180: CHANGELOG `[Non publié]` Corrigé (R2-5, R2-6) and Sécurité (R2-2 with R2-4, R2-3), README verdict, contract and host row, stack README; `.en.md` files in step, line 1 unchanged; `lychee --offline --include-fragments` on them reports only the accepted error. `SECURITY.md` is unchanged: its only ICAP text is the bound of the window (Task 170.110).
- Task 170.190: full suite with the stack and `-Dicap.it.required=true`: 719 tests, 0 failures, 0 errors, 1 skipped (the disabled R2-1 test); `IcapScannerLiveTest` (5), `IcapNoEngineLiveTest` (2 run, 1 skipped) and `AntivirusUploadIcapTest` (12) ran. Log in `repro/review-2/fulltest-phase170.log`. `mvn dependency:tree` is unchanged (ACC-009); no meter name or label changed (ACC-013). Reproductions again: `InfectedLost` gives `422` in all five cases with fail-mode open; `ParserProbe` A4 and A5 are infected (A2 still fails there, because that program uses the multi-answer parser; the scanner uses the one-request mode); `Ipv6Host`: `::1` is refused at startup, `[::1]` sends `icap://[::1]:<port>/avscan` and `Host: [::1]:<port>`; `ReplicaProbe` (seed 42) still accepts 14 marked files in 8 of 12 intervals, as before: R2-1 stays open until Task 170.110.

#### 2026-12-10 08:38:00.000Z - Architecture decisions accepted

The user accepted 13 of the 14 decisions of the architecture description (`docs/dec/en/`): they are adopted from the code, which is the decision of the upstream maintainers (République et canton de Genève). DEC 8dcb4b20 (ICAP canary probe), a decision of this feature, stays proposed until Phase 170 is done.

#### 2026-12-10 08:30:00.000Z - Second critical review: seven findings, Phase 170

A second adversarial review of the ICAP engine at commit 4d1211a (reviewer agent at the highest reasoning effort; full suite with the stack: 703 tests, 0 failures, 0 skipped). No defect gives a wrong verdict from one correctly configured c-icap. The findings, with the reproductions in `repro/review-2/`:

- R2-1 (high): with several c-icap instances behind one address, one of them started without its engine, the documented bound of the unscanned window does not hold. The canary state is held per configured address: a canary that reaches the instance with engine sets SCANNING again, over a NOT_SCANNING set by a clean canary or by the rule of Task 160.110. Files that fit in the preview and reach the instance without engine are then accepted unscanned for as long as that instance runs. Reproduced with a relay over the two test instances: 14 marked files accepted in 8 of 12 probe intervals, fail-mode closed. Also, with one instance the window is up to `probe-interval` plus the probe duration, not "at most `probe-interval`". The engine-less instance answers with a distinct `ISTag` (`CI0001-1B2M2Y8AsgTpgAmY7PhCfgAA`, base64 of the MD5 of an empty string).
- R2-2 (medium): a `200` with `X-Infection-Found` followed by a malformed part (a chunk longer than declared, a close inside the encapsulated headers, an unreadable encapsulated status line, a stray CRLF CRLF in the same read) becomes a technical failure; with fail-mode open the infected file is accepted. Contradicts REQ-005. Reproduced with `FakeIcapServer`.
- R2-3 (medium): the restart rule of REQ-009 has no mechanism, and the committed healthcheck (`OPTIONS`) reports a c-icap without engine as healthy; copied into Kubernetes probes, it keeps such an instance in rotation, which makes R2-1 a likely outcome.
- R2-4 (low): a `204` that carries an infection header is clean (`IcapVerdicts`), against `IcapVendorProfile`. Latent: c-icap does not answer so.
- R2-5 (low): an empty result of a `MalwareScanner` is clean in `AntivirusService`, with no meter and no log, whatever the fail-mode.
- R2-6 (low): an IPv6 literal without brackets passes the validation and gives an invalid request (fails closed).
- R2-7 (low): tests that prove less than they claim (the rule of Task 160.110 tested only with `204`; the thread test of ACC-008 detects Reactor blocking calls only; no test for R2-2; a stale Javadoc).

The user decided to fix them in a new Phase 170, implemented by a subagent, and to describe them in this plan.

#### 2026-12-10 08:25:00.000Z - Architecture description against TXT d08f245d

- The C4 model in `arch/` is extended into an architecture description that follows the architecture requirements of SpecMgr (TXT d08f245d): scope and preconditions, tailored matrix (61 cells: 28 answered, 28 partly, 5 missing input), principles and decisions, security target and public threat model, registers of regulation and constraints, one section per viewpoint with its perspective cells, and a check of the whole with 15 missing inputs (M-01 to M-15) and 3 findings of the architect.
- 14 decisions as specmgr DECs under `docs/dec/en/`: 7 adopted principles (PR04, PR06, PR07, PR14, PR15, PR16, PR17) and 7 architecture decisions, status proposed, origin Inferred from the existing design.
- Every rendered image (17 views, 4 sequence diagrams, 3 class diagrams) is a specmgr svg document under `docs/svg/en/`, re-imported with the same id on each build (`arch/bin/adopt_svgs.py`, `arch/svg-ids.json`).
- Checks: Structurizr MCP `validate` OK; `specmgr lint --all` 42 documents without findings.

#### 2026-12-10 07:55:00.000Z - Second workstation, architecture model, specmgr 0.39.0

- Work continues on a second workstation. Build and tests there: `mvn test` 703 tests, 0 failures, 19 skipped (the live ICAP tests without the stack); with the stack and `-Dicap.it.required=true` 703 tests, 0 failures, 0 skipped.
- C4 architecture model of the whole backend and of this feature in `arch/`: Structurizr workspace with 17 views over the seven R+W viewpoints, code level as UML class diagrams, a static site that opens from disk. A reviewer agent checked it against the `c4-model-review` checklist of SpecMgr feat-250 and against the code; its findings are applied. Not committed yet. Next: rework against the architecture requirements of SpecMgr (TXT d08f245d).
- The decision importer that Structurizr would need to read specmgr DECs belongs to SpecMgr: dfch/biz.dfch.SpecMgr#294.
- specmgr 0.39.0 (sharded layout for UUID documents, ADR type removed): the three feature plans of this repository lint without findings.
- `.gitignore`: an obsolete rule removed (commit 4d1211a).
- A second critical review of the ICAP implementation is started, at the highest reasoning effort.

#### 2026-12-05 15:09:15.000Z - Preview size, wider message, checks on the stack

Checked on the stack what c-icap answers when it does not scan a file for another reason than a missing engine: a file type left out of `ScanFileTypes`, and a file above `MaxObjectSize` on a service path with the size limit on. Both give `204` right after the preview, without `100 Continue`, for a file larger than the preview (type case repeated by hand, size case run once). The rule of Task 160.110 therefore also refuses these files, where the server breaks the contract of REQ-009. The ERROR line and the exception now name the three causes (engine missing, file type not scanned, size limit).

The `Preview` header of a `RESPMOD` now announces what is really sent in the preview: the size of the file when it is smaller than the server's preview, as `c-icap-client` does (the recordings show `Preview: 17` for a 17-byte file). `IcapRecordedRequestTest` compares this header with the recordings.

The `version` attribute of the frontmatter is the version of the specmgr schema: restored to 1.0.0 here and in feat-2-docs-en, and AGENTS.md now forbids changing it.

Full suite with the stack and `-Dicap.it.required=true`: 703 tests, 0 failures, 0 skipped.

#### 2026-12-05 14:56:55.000Z - "Not scanning" state set by the rule of Task 160.110

`IcapScanner` sets the "not scanning" state and logs an ERROR (`Antivirus answered clean without reading the file ...`) the first time a clean verdict comes right after the preview of a larger file without `100 Continue` (`c-icap-clamav` profile). Remaining window, documented in the README and `SECURITY.md` (and `.en`), the stack README and AGENTS.md: files that fit in the preview and arrive before the first larger file, for at most `probe-interval`.

Tests: the fake-server test of the rule now asserts the state, the ERROR line, the refusal of a following small file without a connection, and the reopening by an infected canary; the real-stack test asserts that the small file is refused after the large one. Mutation check, restored: without the state change both tests fail. Full suite with the stack and `-Dicap.it.required=true`: 703 tests, 0 failures, 0 skipped.

#### 2026-12-05 14:35:47.000Z - Phase 160 done: review follow-ups

- Task 160.100 (I2): `record-fixtures.sh` records `no-engine-infected-continue` (3 455 bytes, marker at the end, c-icap started without clamd). Responses in the recording: `ICAP/1.0 200 OK` (the `OPTIONS`), then `ICAP/1.0 204 Unmodified`. There is no `100 Continue`, and the recorded request stops at the final chunk of the preview: `c-icap-client` did not send the rest. The script recorded all cases again; only the two new files were kept, the other recordings were restored.
- Task 160.110 (I2): both conditions hold, so the rule is implemented. Evidence on the stack, with a raw client that sends `Preview: 1024` and prints the status lines: with the engine, 84 requests (PDF, JPEG, PNG, TIFF `II` and `MM`, unknown binary, unknown text; 1 025, 3 000, 200 000 and 5 000 000 bytes; clean, marker at the end, marker inside the preview) and 36 more with other recognised types (ZIP, gzip, executables, GIF, audio, OLE, RTF, HTML, zero bytes): every one got `100 Continue` first. Without engine, 63 requests: every one got `204` with no `100 Continue`. The rule: with the c-icap profile, a clean verdict for a file larger than the preview that was not preceded by `100 Continue` is a technical failure (`IcapVendorProfile.readsWholeFileBeforeClean()`, `false` by default, `true` for `CIcapClamavProfile`); an infection announced right after the preview stays an infection; the canary state does not change. The known window now only concerns files that fit in the preview (1 024 bytes with c-icap). Tests: five fake-server tests on the recording, and a live test that verifies the scanner against the real engine through a local TCP relay, then points the relay at the no-engine c-icap. Documented in README, `SECURITY.md`, CHANGELOG (each with `.en`), the stack README and AGENTS.md. REQ-017 is updated.
- Task 160.120 (I4): `IcapRecordedRequestTest` sends, through `IcapScanner`, the file of five recorded exchanges and compares the chunked body with the one of `c-icap-client`: equal byte for byte (preview, chunks, `0; ieof`, final chunk). Intended differences stay in the headers: `req-hdr`, `Host`, the encapsulated HTTP header, and `Preview`, where the application always announces the server's value and `c-icap-client` announces the file size for a smaller file. `FakeIcapServer` splits the recordings at `ICAP/1.0` after an empty line, without the application's parser; a parser test checks that both find the same boundaries.
- Task 160.130 (G6): tests for each rejection named in the review, at the parser and through `IcapScanner` (technical failure), and for an unreadable or too large `X-Violations-Found` count (infected, `UNKNOWN`). No code change. Found on the way: the 1 024-byte limit of a chunk line includes its CR; the test pins this.
- Task 160.140 (S4, S5): `testutil/IcapFixtures` and `testutil/AntivirusLogCapture` replace helpers copied in several test classes; no assertion changed; `AntivirusServiceTest` is not touched. `readHead` follows the `CRLF CRLF` end byte by byte and copies the header buffer once.
- Task 160.150 (S7): `ClamdScanner.probe()` bridges the same `CompletableFuture` to the `Mono` (`Mono.fromFuture`) instead of waiting for it. `ClamdScannerTest` and `AntivirusServiceTest` are unchanged and green. `ClamdProbeTest` pins what is seen from outside; four of its five tests were green before the change (exact failure line, silence of a `PING` that fails after the timeout, interrupted re-probe), the fifth (the subscriber is not blocked) was red.
- Mutation checks, each restored from a copy and checked with `cmp`: 21, all caught (rule off in the profile, on the fake server and on the live test; each of the three conditions of the rule; chunk size in upper case; no `ieof`; split two bytes early; seven parser rejections and two profile checks removed; header-end matcher; interruption not handled; failure message from the cause; `PING` as a Reactor task).
- Task 160.160: full suite with the stack and `-Dicap.it.required=true`, from the Surefire reports: 703 tests in 54 classes, 0 failures, 0 errors, 0 skipped; live classes `AntivirusUploadIcapTest` 12, `IcapScannerLiveTest` 5, `IcapNoEngineLiveTest` 2. The stack was then stopped (`down -v`).

#### 2026-12-04 21:16:15.000Z - Review finding G1: no scan before the first infected canary

The user chose to document the unscanned window and to start the scanner in a "not verified" state (review items G1 and I3). `IcapScanner` has three canary states: not verified (from the start of the pod), scanning (last canary infected), not scanning (last canary clean). A scan is sent only in the scanning state; in the other two it is a technical failure, so `fail-mode` decides. A canary without a verdict leaves the state unchanged.

Consequence, documented: a pod that starts while the ICAP server is unreachable refuses uploads (with `fail-mode=closed`) until its first successful probe, at most `probe-interval` after the server is back; before this change the first upload after the server came back was scanned at once.

Documented for operators (README and `.en`, `SECURITY.md` and `.en`, stack README, `application.yml`, CHANGELOG and `.en`, AGENTS.md): a c-icap that restarts without engine between two probes gives clean verdicts until the next probe of each pod. The start order of REQ-009 is the protection; a shorter `probe-interval` narrows the window. REQ-008, REQ-017, ACC-019 and ACC-020 are updated.

Tests: `IcapScannerTest` verifies the scanner with a probe before each scan (`FakeIcapServer.enqueueFirst`), asserts that a scan before the first infected canary fails without opening a connection, and checks the TLS failures through the probe (the only request an unverified scanner sends). `IcapCanaryTest`: a startup canary without a verdict refuses uploads until an infected canary. `IcapScannerLiveTest` loses its scan-before-probe test, which can no longer happen (c-icap always announces a `Preview`), and asserts the refusal instead: 4 tests instead of 5. Mutation check, reverted: with the scanner starting as verified, the three new assertions fail.

Full suite with the stack and `-Dicap.it.required=true`: 636 tests, 0 failures, 0 skipped (17 live tests). The stack was then stopped.

#### 2026-12-04 21:03:32.000Z - Review fixes

A `feat-reviewer` review of `fork/main..feat-1-icap-antivirus` found no defect that gives a wrong verdict. What was done, by finding:

- E1: the commit "client ICAP (RFC 3507) non bloquant" held the EICAR string as a split literal in `IcapScannerLiveTest`, which javac folds into one constant (AGENTS.md rule, ACC-007). With the user's approval the branch was rewritten: `EicarCanary` and its use moved into that commit, the next commit kept its tree, the six later commits replayed unchanged. The final tree is identical; no commit of the range holds the literal (pickaxe, a grep of every commit's tree, and the class files of both rewritten commits compiled and checked). Force-pushed with a lease on the old tip.
- Real stack, before the fixes: the 18 live tests on the pushed HEAD with `-Dicap.it.required=true`: 18 run, 0 failures, 0 skipped (ACC-007, real-stack half of ACC-020).
- Documentation (G8, D1, D2, D3, I7): `SECURITY.md` (and `.en`) covers both engines and the canary; fail-open logs an ERROR (Javadoc, REQ-006, ACC-020); the ICAP probe is bounded per step, at most twice `timeout` (README, Javadoc, REQ-007); `docs/api.md` (and `.en`) has the `503 ANTIVIRUS_UNAVAILABLE` row (the OpenAPI spec lists no upload error codes, so it is unchanged); the `application.yml` ceiling comment covers ICAP; the stack README names the three live tests and says the stack is checked on amd64 only.
- Code (S1, S2, S3): request buffers built and canary state read on subscription (`Mono.defer`); the write error ignored after an early answer is logged at DEBUG; dead code removed (`IcapVendorProfile.name()`, `IcapHeaders.toString()`, the boolean of `IcapResponseParser.end()`, `AntivirusUploadSupport.PROPERTIES`).
- Configuration (I5, G7): `ANTIVIRUS_ICAP_TLS`; tests that `ANTIVIRUS_ENGINE=icap` and the `ANTIVIRUS_ICAP_*` placeholders bind from `application.yml`.
- Tests (G2 to G5): canary timeout and technical failure (probe fails, "not scanning" state unchanged); `OPTIONS` other than 200 and a service without `RESPMOD` (probe fails, no canary); canary log lines pinned; TLS wiring through a named SSL bundle, and an unknown bundle failing startup; threads of a full ICAP probe; a scan subscribed twice. Mutation checks, each reverted: scanner without `Mono.defer`, canary timeout setting the state, canary failure clearing it, `OPTIONS` status check removed, `Methods` check removed, canary log text changed, a `block()` inside the probe, bundle name ignored, placeholder typo. All nine caught.
- Scripts (S6): `record-fixtures.sh` restores the stack on any exit and waits on the container state instead of `sleep`; run once against the stack: eight exchanges recorded with the same statuses and infection headers as the committed recordings, which were kept; stack healthy at the end. The install script takes the JDK path from `dpkg --print-architecture` and checks it before writing `~/.mavenrc`. shellcheck: nothing.
- I6: of `bin/`, only the verify script and the raw ICAP client go into the upstream PR (Decisions Made, 2026-12-12 07:40, Task 150.130).
- Not done at that time: G1, which waited for the user's decision (done in the next update); I2 needs a no-engine recording with a file larger than the preview; I4, G6, S4, S5 and S7 are left as they are. `docs/api.md` still lacks the `503 STORAGE_UNAVAILABLE` row, which predates this branch.

Full suite with the stack and `-Dicap.it.required=true`: 636 tests, 0 failures, 0 skipped (the live, native and Ghostscript tests ran).

#### 2026-12-04 18:12:40.000Z - One-off lint pass before the PR

At the user's request, linters run once on the files of the branch (nothing committed but the fixes; a lint feature may come later). Findings counted only on lines changed against `fork/main`. `javac -Xlint:all`: 2 findings; fixed a deprecated `HttpStatus` constant in a new test; `serialVersionUID` of `IcapProtocolException` left out, like every other exception of the repository. PMD (Maven plugin, default rules): nothing on changed lines; it did not analyse test code (no command-line switch for it), and running the PMD command-line tool on the tests was first denied by the agent's permission check, then run at the user's explicit request (PMD 7.7.0, the plugin's version; its launcher uses the `java` of the `PATH`, so Java 21 had to come first, since PMD 7.7.0 cannot read Java 25 class files): 19 findings on changed lines, 3 fixed (unused import, useless parentheses, a labelled-continue loop in `FakeIcapServer` rewritten), 16 kept (`AvoidUsingHardCodedIP` on deliberate `127.0.0.1` in tests, `TooManyStaticImports` for AssertJ and Mockito, both as in the existing tests). SpotBugs (max effort, low threshold, main and tests): 13 findings on changed lines; fixed `IcapHeaders.all()` returning its internal list and made `IcapScanner` final; the other 11 kept with reasons (package-private mutation of `IcapHeaders`, deliberate `latch.await` in hanging mocks, fixed-seed test data, `throws Exception` on test methods, catch-all in the test certificate helper). shellcheck: one real bug fixed in `bin/100-160-00-install-build-tools.sh` (SC2337: `| grep -q` under `pipefail` can report an installed package as missing). hadolint: DL3008, the c-icap packages now pinned to exact versions (stable thanks to the snapshot); image rebuilt. `docker compose config`: valid. yamllint: only `line-length` (80) and `document-start`, which the repository does not follow (134 lines over 80 in `application.yml` before this branch). lychee: already done. Full suite with the rebuilt stack: 625 tests, 0 failures, 0 skipped.

#### 2026-12-04 17:42:40.000Z - Documentation done (Tasks 150.100, 150.110, 150.120, 150.140)

French: README (introduction, architecture diagram, Antivirus section rewritten as common policy plus `clamd` and `icap` engines with the server-side contract, stack table, upload error table, configuration table with `ANTIVIRUS_ENGINE` and `ANTIVIRUS_ICAP_*`, "Lancer les tests" with the stack, project tree, deployment, metrics), the corrected "Tester avec EICAR" note, the `INFECTED_FILE` line of `docs/api.md`, the Javadoc of `AntivirusProperties`, `InfectedFileException`, `AntivirusUnavailableException` and the clamd-only comments of `UploadController`, `GlobalExceptionHandler` and `CorruptFileException`, the `app.antivirus` comments of `application.yml` (dev profile included), and the CHANGELOG under `[Non publié]` (Ajouté: the ICAP engine and the REQ-018 startup error; Modifié: the antivirus documentation). The README heading is now "Antivirus", anchor `#antivirus` (was `#antivirus-clamav`); the one link to it is updated. Also corrected in the README: fail-open logs an error, not a WARN (the existing behaviour).

English: the same changes in `README.en.md`, `docs/api.en.md` and `CHANGELOG.en.md`, line 1 unchanged; glossary of feat-2-docs-en updated (new anchor, "engine", "canary probe"). `lychee --offline --include-fragments` on the changed files reports only the accepted `https://…` of a quoted log message. Fork-only: AGENTS.md (Java 21 for Maven, ICAP tests and their switch, Spring-context test list, EICAR rule, engine settings, server contract and canary, test-only Docker material). Full suite: 625 tests, 0 failures, 18 skipped (no stack).

#### 2026-12-04 17:32:17.000Z - Phase 140 done

Task 140.140 (ACC-007): `AntivirusUploadIcapTest` posts multipart files to `/api/upload/tok` in a reduced Spring context: real HTTP layer, `UploadController`, `GlobalExceptionHandler` and antivirus chain against the real stack; session, storage and PDF/image processing are mocks (like `DocumentControllerTest`, to keep the native libraries out), with `bufferFilePart` reading the real part. EICAR, the marker at the end of PDF, JPEG, PNG, TIFF and an unrecognised file, and the marker at the end of a file 64 KB under the 50 MB ceiling give `422 INFECTED_FILE`, with the signature and the `ISTag` in the log and nothing processed or stored; clean files of each format give `200`. 12 tests, all pass with the stack. The skip is per test (`@BeforeEach`): a class-level abort in `@BeforeAll` made the tests disappear from the Surefire report instead of showing as skipped. Task 140.150 (ACC-004): `AntivirusUploadIcapUnreachableClosedTest` (`503 ANTIVIRUS_UNAVAILABLE`, `Retry-After`, nothing stored) and `...OpenTest` (`200`, ERROR logged), no stack needed. ACC-004 wording corrected: fail-open logs an ERROR, the existing pinned behaviour.

Task 140.105 (ACC-015): `AntivirusServicePolicyTest`, 8 tests with a mocked `MalwareScanner`. Task 140.155 (ACC-020, fake-server part): `IcapCanaryTest`, 4 tests (infected canary keeps the service available; clean canary refuses uploads with `closed` without opening a scan connection, lets them through with `open`, until an infected canary; the canary changes no scan meter). Task 140.110 (ACC-008): `AntivirusThreadsTest`, 3 tests (the clamd library call runs on `boundedElastic` even when subscribed from a non-blocking thread; an ICAP scan subscribed from a non-blocking thread completes on `reactor-tcp` and `parallel` threads only, where Reactor refuses `block()`; the synchronous service probe fails loudly if run on a non-blocking thread). Task 140.120: ACC-010 by `IcapPropertiesTest`, `AntivirusConfigurationTest` and `IcapScannerTest` (Max-Size ERROR at the first probe); ACC-013 by the pinned meter test. Task 140.145: the switch is in `IcapTestEndpoint`; the full suite ran with it. Task 140.160: `pom.xml` unchanged since `fork/main` and `mvn dependency:tree` identical (ACC-009); ACC-002 and ACC-023 pass after Phases 110 and 130.

Full suite with the stack and `-Dicap.it.required=true`: 625 tests, 0 failures, 0 skipped. Without the stack: 625 tests, 0 failures, 18 skipped (the live and endpoint tests, visible in the report).

#### 2026-12-04 17:21:29.000Z - Task 140.100 done: fake ICAP server

`testutil/FakeIcapServer` on Reactor Netty `TcpServer`: one script per accepted connection, steps triggered by what the client has sent (ICAP headers, n-th last chunk, byte count), reply with or without delay, close or keep open; it records the bytes of each connection and its close. Replies are the recordings of Phase 115, split per response by the application's own parser; hand-written replies only for what c-icap does not produce on demand. `testutil/TestCertificates` generates the TLS material at test time with the JDK `keytool` (EC, two-day validity, SAN chosen per test).

`IcapScannerTest` (27 tests, stable over 4 runs) covers ACC-003 (every listed case), ACC-005, ACC-006, ACC-011, ACC-012, ACC-018 (options checks logged once per change; the ISTag log line is tested in `AntivirusServiceTest`) and ACC-019. Early final response: a server that answers during the upload and keeps reading gets its answer used; a server that answers and closes with unread data may reset the connection and wipe the answer, so that test asserts "infected or technical failure, never clean".

Mutation checks: ignoring the preview, not closing on cancellation and treating a truncated body as clean are all caught. Two are not, for reasons stated here: (1) removing the explicit host name check, because Netty 4.2 client contexts verify the host name by default (`SslContext.defaultEndpointVerificationAlgorithm`); the check is now set once on the `SslContextBuilder` so a JVM-wide property cannot switch it off, and the wrong-host test asserts the exact cause ("No subject alternative DNS name matching localhost"); (2) propagating write errors instead of waiting for the answer, because a write failing before any answer depends on TCP timing and cannot be produced reliably; the never-clean property is what the test proves.

Full suite with the stack started from scratch: 596 tests, 0 failures, 0 skipped. A run with `-Dicap.it.required=true` while the stack was down failed the six live tests instead of skipping them, as ACC-017 intends.

#### 2026-12-04 16:39:27.000Z - Phase 130 done: ICAP wired into the service

Task 130.100: `Engine.ICAP`; `AntivirusConfiguration` builds `IcapScanner` with the vendor profile, the TLS context from the SSL bundle when `tls=true`, and the limits it compares `OPTIONS` with. `IcapProperties` is registered; `application.yml` has `app.antivirus.icap.*` with `ANTIVIRUS_ICAP_HOST`, `_PORT` and `_SERVICE`. The host is required only when the antivirus is enabled, so the dev profile still starts with `engine=icap`. Task 130.110: `Max-Size` below the ceiling gives an ERROR, `Max-Connections` below `max-concurrent` and `Options-TTL` below `probe-interval` a WARN, each logged when the value changes rather than at every probe; a changed `ISTag` is logged at INFO. Task 130.120: `ScanVerdict.Infected` carries the cleaned `ISTag`; `Malware detected ... istag=...` for ICAP, unchanged text for clamd (pinned test passes). Task 130.130: `Antivirus engine=... enabled=... <scanner>` at startup, logged by the configuration so the pinned "ready" line stays unchanged. Task 130.135: REQ-018 ERROR for clamd. Task 130.140: the EICAR canary (REQ-017) in every probe, after `OPTIONS`, bounded by `timeout`; a clean canary sets a "not scanning" state in `IcapScanner`, so every upload scan is a technical failure (fail-mode decides) until an infected canary; the canary bypasses `AntivirusService`, so no scan meter and no malware log. The EICAR string is kept Base64-encoded (`EicarCanary`): javac folds concatenated constants, so a split literal would still put the full string into the class file. The gauge description now says "moteur antivirus".

Tests: `AntivirusConfigurationTest` (7: engine selection, engine log line, host required only when enabled, unknown engine, REQ-018 ERROR and its absence; ACC-022 met), a log test for the ISTag line, `IcapScannerLiveTest` now checks the canary and the ISTag. New compose service `c-icap-no-engine` (profile `no-engine`, port 1345): a real c-icap started without clamd; `IcapNoEngineLiveTest` (variable `ICAP_TEST_NO_ENGINE_ENDPOINT`) shows the probe DOWN, the "not scanning" state, and a `503` for an upload with `fail-mode=closed`: the real-stack part of ACC-020. Full suite: 569 tests, 0 failures; 6 skipped without the stack, 0 with it and `-Dicap.it.required=true`.

#### 2026-12-04 16:31:23.000Z - Phase 120 done: ICAP client

`IcapProperties` in package `config` (`app.antivirus.icap.*`; host and service validated, since both go into the request line), and in the new package `service.icap`: `IcapRequestEncoder` (fixed synthetic HTTP headers, exact `Encapsulated` offsets, 64 KB chunks that are slices of the upload), `IcapResponseParser` (hand-written, incremental, 16 KB header limit, body discarded chunk by chunk, folded headers kept as lines, truncated body reported), `IcapOptions`, `IcapVendorProfile` and `CIcapClamavProfile` (`X-Infection-Found`, folded `X-Violations-Found`, `X-Virus-ID`), `IcapVerdicts` (REQ-004 rules; signature names cleaned; `UNKNOWN` when unreadable), `IcapText` (REQ-011), `IcapScanner` (new connection per request, connect timeout, OPTIONS probe bounded by `timeout`, RESPMOD with or without preview, `0; ieof`, `100 Continue`, early final response with the write error ignored, connection closed on every outcome, optional TLS with host name check). Not wired yet: `engine=icap` is Phase 130.

Correction: the existing SSL bundle is named `trustStore`, not `truststore` (REQ-014 updated; `S3Configuration` uses the same name).

Tests: `IcapResponseParserTest` (26: the eight recordings whole, byte by byte and in random slices, plus broken input), `IcapVerdictsTest` (14), `IcapRequestEncoderTest` (7), `IcapPropertiesTest` (5). Beyond the plan, `IcapScannerLiveTest` (5) runs the scanner against the real stack (no preview, `0; ieof`, `100 Continue`, EICAR, marker at the end of a 20 MB file, empty file): all pass with `ICAP_TEST_ENDPOINT=127.0.0.1:1344`. Its helper `testutil/IcapTestEndpoint` already implements the skip and the `-Dicap.it.required=true` switch of ACC-017; without the variable the 5 tests are skipped, with the switch they fail. Full suite without the variable: 560 tests, 0 failures, 5 skipped.

Found on the way: (1) a bug in the test stack, fixed: after a recreate, the socket left in the volume made the image's `/init` delete its wait link and stop clamd after 30 minutes, while the health check still passed; the entrypoint now removes the stale socket. With clamd gone, c-icap answered `500` and the client reported a technical failure, as it should. (2) For an empty file, c-icap logs "No preview data, can not get required info to scan" and returns the content unchanged (`200`), so the verdict is clean; harmless for an empty file.

#### 2026-12-04 15:46:11.000Z - Phase 115 done: test stack, recordings, checks

Task 115.100: the stack is in `src/test/docker/icap/` (compose file, c-icap Dockerfile from a dated Debian snapshot, `c-icap.conf`, `virus_scan.conf` with `DefaultEngine clamd` (the default `clamav` engine is another module), `clamd_mod.conf`, `clamd.conf` with `AlertExceedsMax yes`, the `.ndb` test signature, a French README with the server-side contract). Two problems found and solved on the way, both described in the stack README: the image's `/init` changes the owner of `/var/lib/clamav`, so the test signature is copied, not mounted; and the host AppArmor profile of the Ubuntu package `clamav-daemon` attaches to the clamd of the container under rootless Docker.

Task 115.110: `record-fixtures.sh` records eight exchanges through a `socat` relay into `src/test/resources/fixtures/icap/` (OPTIONS; clean and infected, each with `0; ieof` and with `100 Continue`; engine down while c-icap runs, both ways; c-icap started without engine). Inputs are fixed bytes; the infected cases use the test marker, so no EICAR is committed. A `.gitattributes` keeps the `.bin` files byte-exact and the stack files LF.

Task 115.120: all checks as expected; results in Design Notes "Confirmed on the test stack". The no-engine case (`204` for an infected file, `OPTIONS` still `200`) is confirmed, which backs REQ-009 (start order) and REQ-017 (EICAR canary). The full Maven suite is unchanged by this phase (no Java change).

#### 2026-12-04 14:29:44.000Z - Phase 110 done: scanner abstraction

New `MalwareScanner` (`scan`, `probe`, `refreshAfterFailedProbe`, `describe`), `ScanVerdict` (sealed: `Clean`, `Infected`) and `ProbeResult`. `ClamdScanner` holds the clamd code: `ClamavClient`, the PING bounded by `timeout`, the client rebuild, the clamd log lines with the same text. `AntivirusService` keeps the policy: enabled flag, `scan-timeout`, fail-mode, meters, gauge, scheduling; its only constructor takes a `MalwareScanner`. `app.antivirus.engine` (`ANTIVIRUS_ENGINE`, default `clamd`) is an enum with the single value `CLAMD` for now; `AntivirusConfiguration` selects the scanner with an exhaustive `switch`, and an unknown value fails the binding at startup. `ICAP` is added in Task 130.100, together with its scanner.

Behaviour: unchanged, as the pin-down tests show (ACC-001, ACC-002 and ACC-023 pass after Phase 110). Two internal differences, both invisible from outside: `InfectedFileException` now carries an immutable list instead of a set (same names, same order, same log text); and an unexpected `ScanResult` type, which the sealed library type cannot produce, is now recorded once as an error instead of twice.

Tests: `AntivirusServiceTest` changes only in its setup (constructor helpers, the new `engine` argument). New `ClamdScannerTest` (10 tests: verdict mapping, failure as an error, scan off the calling thread, PING up, down and bounded, rebuild, description). `AntivirusPropertiesTest`: default engine, `ANTIVIRUS_ENGINE`, unknown value rejected. `AntivirusWiringTest`: the scanner bean is a `ClamdScanner`. Full suite: 503 tests, 0 failures, 0 skipped.

#### 2026-12-04 12:49:15.000Z - Pin-down tests before the refactor (Tasks 105.110 to 105.140)

The user asked whether the current behaviour is pinned down before the change. Phase 105 covered only the probe, the re-probe and the client rebuild (ACC-002). Added ACC-023 and Tasks 105.110 to 105.140: 29 tests in `AntivirusServiceTest`, `GlobalExceptionHandlerTest`, `UploadControllerTest` and the new `AntivirusPropertiesTest` and `AntivirusWiringTest` (Spring context). ACC-021 (finding TEST-3) and the scan-timeout part of finding TEST-5 are now covered before the refactor; Task 140.125 is done early. Mutation checks, each restored afterwards, were all caught: infection counter removed, infected scan marking the service unavailable, fail-mode always open, log text changed, controller swallowing antivirus errors, default port changed, `@Scheduled` removed, 422 changed to 400. Full suite: 490 tests, 0 failures, 0 skipped.

#### 2026-12-04 12:15:22.000Z - Phase 105 done

Task 100.160: the owner ran the install script; the verify script passes (Maven 3.9.12 on Java 21.0.13, Ghostscript 10.06.0, Docker 29.10.1). Its version check now runs `mvn -B`, because the coloured output of `mvn -v` broke the parsing. Baseline `mvn test` on the unchanged code: 453 tests, 0 failures, 0 skipped (the native and Ghostscript tests ran).

Task 105.100: eight new tests in `AntivirusServiceTest` for the clamd startup probe (success, failure, hung ping bounded by `timeout`, no rebuild at startup), the re-probe (both directions, gauge) and the client rebuild after a failed re-probe (the next probe and scan use the new client; no rebuild after a successful probe; no probe when disabled). To observe the rebuild, the constructor of `AntivirusService` that takes a client factory is now package-private instead of private; no behaviour change. A mutation check (rebuild disabled) makes the rebuild test fail. Full suite: 461 tests, 0 failures, 0 skipped. ACC-002 is met before Phase 110; it is checked again after Phase 110 and Phase 130.

#### 2026-12-04 12:08:54.000Z - Task 100.160 added: build tools

Maven is not installed on nxt, and its only JDK is Java 25 while the POM targets Java 21. Added Task 100.160 with an install script (owner, sudo) and a verify script (agent), one script per task in `bin/` as in the LlmOps repository. `JAVA_HOME` goes into `~/.mavenrc`, which the `mvn` launcher reads itself: `~/.bashrc` returns early for non-interactive shells, and the other Maven projects on nxt also target Java 21. Phase 105 starts once the verify script passes.

#### 2026-12-04 11:47:13.000Z - Phase 100 tasks done

Task 100.120: findings R8, CFG-1, TEST-3 and TEST-5 of FEAT feat-1-code-review are in REQ-007, REQ-018, ACC-015, ACC-021 and ACC-022, with Tasks 130.135 and 140.125. Task 100.140, checked in the Netty 4.2.18 and Reactor Netty 1.3.7 source: the default resolver of `TcpClient` honours the DNS record TTL; Netty's `HttpResponseDecoder` rejects `ICAP/1.0`, so the ICAP response decoder is hand-written. Maven is not installed in this environment, so the checks were made in the source of the versions in the POM, not by running them.

#### 2026-12-04 11:42:48.000Z - Own branch, PR target decided

The plan commits moved from `feat-2-docs-en` (already merged into `fork/main` as dfch/ge-televerse-back#12) to the branch `feat-1-icap-antivirus`, based on `fork/main`. Task 100.110 is done: the upstream PR targets `opensource`, so the blocker is removed.

#### 2026-12-04 10:15:33.000Z - Canary probe added

The user decided Task 100.150: every probe of the ICAP engine also scans EICAR and expects an infected verdict (REQ-017, ACC-020, Tasks 130.140 and 140.155). A clean canary verdict makes the service unavailable, so `fail-mode` applies instead of every upload passing as clean.

#### 2026-12-04 09:25:00.000Z - Second refinement applied

Applied the refinement findings except the AGENTS.md branch name (it waits for upstream's answer on the PR target branch). Main changes:
- REQ-009 now covers the c-icap start order (c-icap without engine answers every scan with `204`), the shared socket that `clamd_mod` needs (it never uses INSTREAM, so `StreamMaxLength` moves to the clamd engine only), the exact `avscan` alias, catch-all `ScanFileTypes` and `AlertExceedsMax yes`.
- New Design Notes "Facts checked in the source", "c-icap without engine" and "Custom test signature"; the stack, the EICAR facts and the TLS test material are corrected.
- ACC-007 is prose again (the nested list broke the specmgr parser) and names the expected signatures; ACC-001 covers `ClamdScannerTest`; ACC-014 is back in order and always applies; added ACC-018 and ACC-019.
- New Phase 115 (stack, recordings, checks on the stack) before the client is written. Tasks 140.130 and 140.135 moved to Task 115.100 and Task 115.110, Task 110.140 to Task 110.125. Added Tasks 100.150, 115.120, 140.150, 140.160 and 150.140; Task 100.130 done.

#### 2026-12-04 09:10:50.000Z - Test strategy revised

ACC-007 no longer relies on EICAR appended to files, which ClamAV does not detect; a custom test signature proves that every allowed format and the whole file are scanned. The c-icap + ClamAV stack is committed in `src/test/docker/icap/` with a readiness healthcheck. Added ACC-015 (service tests with a mocked `MalwareScanner`), ACC-016 (fake server replays responses recorded from the real stack), ACC-017 (switch that makes the integration test fail instead of skip), and Tasks 110.140, 140.105, 140.135 and 140.145.

#### 2026-12-04 07:03:44.000Z - ACC-014 aligned with "landed"

ACC-014 now updates the `.en.md` files only if FEAT feat-2-docs-en has landed (merged into `fork/main`), as Task 150.120 says. feat-2-docs-en now finds drift against `upstream/opensource`; the rules of this FEAT (same commits, source comments unchanged) stay valid.

#### 2026-12-03 17:40:11.000Z - "Landed" defined with feat-2-docs-en

Task 150.120: "landed" means merged into `fork/main`. If feat-2-docs-en has not landed, its Task 120.150 translates the French changes of this feature before it merges, so no change is left untranslated.

#### 2026-12-03 15:59:22.000Z - Aligned with feat-2-docs-en drift rules

Task 150.120 and ACC-014 now update the `.en.md` files in the same commits as the French changes and keep their source comments, as FEAT feat-2-docs-en requires; Task 150.130 keeps the `.en.md` files out of the upstream PR.

#### 2026-12-03 13:39:30.000Z - Plan refined

Applied the plan review findings. Main changes: the `Max-Size` check is now best-effort, because RFC 3507 does not define that header, and the protection against unscanned pass-through is a server configuration contract with an integration test (EICAR in an image, EICAR at the end of a large file). Added the encapsulation format, Preview details, header parsing, early and truncated responses, response size limits, the file name rule, header cleaning for logs, TLS through the existing SSL bundle, and tests for the clamd probe before the refactor. Removed BlockHound and Testcontainers. Kept metrics unchanged. Facts about c-icap behaviour are marked for checking in Task 100.130.

#### 2026-12-03 13:23:35.000Z - Created

Plan drafted from the analysis of `AntivirusService`, `AntivirusProperties`, `UploadController` and the README Antivirus section at upstream `opensource`@b9d4b9f.

### Decisions Made

<!-- Newest entry first -- prepend new entries directly below this comment. -->

#### 2026-12-13 14:45:00.000Z - No pointer to findings under coordinated disclosure

The user decided that the public texts do not point to findings reported privately, and do not say that a private register of such findings exists. Five passages of this plan, `arch/README.md` and `arch/docs/04-system.md` are removed or reworded, here and in commit 4 upstream; their text is kept in the private threat model, which git excludes. The user also decided to remove them from the history of the public fork branches.

#### 2026-12-13 14:30:00.000Z - Generated site stays out of the upstream PR

The user decided that `arch/static/` does not go into the upstream PR: it is 54,000 of the 62,000 lines of commit 4, `bin/build.sh` rebuilds it, and it bundles third-party JavaScript (JointJS under MPL-2.0, jQuery, Bootstrap, dagre, graphlib, crypto-js, Structurizr) that GE's `NOTICE` does not list. The upstream copy ignores `static/`; its `arch/README.md` and `docs/13` say to build the site first. Commit 4 upstream: 82 files, 7,888 lines. The fork keeps its committed site.

#### 2026-12-13 14:12:00.000Z - SPDX headers in our code files

The user decided that every code file we add starts with `SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch` and `SPDX-License-Identifier: Apache-2.0`, and that every GE file we change gets `SPDX-FileCopyrightText: État de Genève` (spelling of GE's `NOTICE`) as the first line of the same header. GE uses no headers; if it rejects them, they are changed or removed. Applied upstream to 68 added and 12 changed files (commits 1, 2 and 4), and in the fork to 77 added and 12 changed files; Markdown, SVG, binary fixtures and generated files have none. Full suite: 727 tests upstream, 722 in the fork, 0 failures (the three live ICAP classes skipped without the stack).

#### 2026-12-13 13:22:00.000Z - No mention of agents, LLMs or SpecMgr upstream

The user decided that nothing that goes to GE mentions agents, LLMs or SpecMgr, and that GE must be able to read every document without them. Prose only: the folder `.specmgr/`, the metadata block of the SVG files, the SVG import script and the commit scope `docs(specmgr)` stay. References to the fork-only contributor guide are replaced by the public source (README, CONTRIBUTING.md) or dropped. Plan entries that are only about fork tooling are left out of the upstream copy. The fork copy keeps its text.

#### 2026-12-12 07:40:00.000Z - Two plan scripts go into the upstream PR

The user decided that two scripts of `.specmgr/feat/feat-1-icap-antivirus/bin/` go into the upstream PR: `100-160-01-verify-build-tools.sh` (read only: Maven 3.9+ on Java 21, `gs`, Docker) and `160-110-00-icap-raw-client.py` (it shows the ICAP status sequence behind the rule of Task 160.110, so GE can check it on its own c-icap). `100-160-00-install-build-tools.sh` stays out: it sets up the fork owner's workstation with `sudo`. In the upstream copy, the verify script does not name the workstation and the plan does not link the install script. This replaces the decision of 2026-12-04 21:01 for these two scripts.

#### 2026-12-10 10:13:00.000Z - Open inputs of the architecture description not asked of GE

The user decided not to ask the maintainers at GE for the 14 open inputs of the architecture description (M-01 to M-15 without M-05, `arch/docs/13-description-check.md`). They stay recorded as gaps in the description; they matter only for a complete description or a formal architecture review.

#### 2026-12-10 08:55:00.000Z - R2-1: refuse the `ISTag` of a c-icap without engine

The user chose option C of the update of 2026-12-10 08:45 for Task 170.110. The live stack showed that c-icap computes its `ISTag` once at start from the ClamAV and signature versions, that a reload does not change it, and that replicas started at different signature versions keep different `ISTag` values; a single reference `ISTag` (option A) would therefore make clean answers of the other replicas fail for as long as they run. A set of confirmed `ISTag` values (option B) would fail uploads to a replica until a canary reaches it. Option C refuses only the `ISTag` of a c-icap without engine, which is always the same: no cost to availability, and it closes the reproduced failure together with the canary healthcheck of R2-3. It is specific to c-icap and does not detect other ways of not scanning; the documentation says so.

#### 2026-12-10 08:30:00.000Z - Findings of the second review fixed in Phase 170; `ISTag` check reconsidered

The user decided to fix the seven findings of the second review (update of 2026-12-10 08:30) in Phase 170, with a subagent, and to describe them openly in this plan. Finding R2-1 removes the basis of the decision of 2026-12-05 15:15: the bound of the unscanned window that it relied on does not hold with several c-icap instances behind one address. Task 170.110 therefore brings back a per-answer `ISTag` check for the `c-icap-clamav` profile; its behaviour on a signature reload is checked on the live stack before the design is fixed.

#### 2026-12-05 15:15:31.000Z - `ISTag` check dropped

The user decided to drop the check of the `ISTag` of every answer (review item I1, planned for a while as a separate FEAT with the fork issue dfch/ge-televerse-back#13, now closed as not planned; its plan was never merged). After Phase 160 and the "not scanning" state set by the rule of Task 160.110, the remaining window is limited to files of at most the preview size that arrive before the first larger file, for at most `probe-interval`, on a server that broke the start order of REQ-009. The check would cost a comparison on every scan, a shared on-demand canary and two more decisions for that remainder. The reasoning and the design sketch are in the issue.

#### 2026-12-05 14:56:55.000Z - A clean answer without `100 Continue` sets the "not scanning" state; interrupted probe kept

The user decided the two choices left open by Phase 160. First, when the rule of Task 160.110 fires, the scanner enters the "not scanning" state at once, as after a clean canary: the pod then refuses every upload, small files included, until an infected canary. A misfire of the rule costs at most `probe-interval` of refused uploads on that pod. Second, the handling of an interrupted probe in `AntivirusService` stays as Phase 160 made it, for both engines.

#### 2026-12-05 14:47:47.000Z - Rule scope of Task 160.110 confirmed

The user confirmed the first choice of the entry below: the rule applies to any clean verdict given without `100 Continue` for a file larger than the preview, not only to a `204`. The other two choices (canary state, interrupted probe) are still open. The `ISTag` check (review item I1) was deferred at that time and dropped later, see dfch/ge-televerse-back#13.

#### 2026-12-05 14:35:47.000Z - Phase 160: rule on any clean verdict, interruption handled in the service

Three choices made during Phase 160, to be confirmed by the user:

- The rule of Task 160.110 applies to any clean verdict given without `100 Continue` for a file larger than the preview, not only to a `204`: a `200` with an encapsulated `200` would mean the same thing (the server judged a file it did not read). Only the `204` was seen on the stack.
- The rule does not change the canary state. Setting "not scanning" at once would also refuse the small files until the next probe; this is a change of the scan path and is left with review item I1.
- Task 160.150: the thread that waits for the probe is in `AntivirusService`, so its interruption is handled there (`Antivirus probe interrupted <engine>`, engine unavailable, interrupt flag kept). For clamd the line is the same as before. For icap it replaces an exception that `block()` threw in that case. The `PING` stays in its `CompletableFuture` and is not moved to `boundedElastic`: a `PING` stuck in `connect` would hold a thread of the pool that PDF and image work share, and a `PING` that fails after the timeout would be logged by Reactor as a dropped error.

#### 2026-12-04 21:16:15.000Z - Unscanned window documented, no scan before a first infected canary

The user chose, for review finding G1, to document the window in which a c-icap restarted without engine gives clean verdicts (up to `probe-interval`) and to refuse scans until the first infected canary. Checking the `ISTag` of every answer and running the canary on a change (review item I1) would close most of that window, but it changes the scan path and needs concurrent canaries merged into one: left for a follow-up feature.

#### 2026-12-04 21:01:18.000Z - Plan scripts stay out of the upstream PR; branch history rewritten

The user decided that `.specmgr/feat/feat-1-icap-antivirus/bin/` does not go into the upstream PR: its scripts set up the fork owner's workstation and name the agent tooling. The rest of this FEAT folder still goes in (decision of 2026-12-04 12:05:02).

The user also decided to rewrite `feat-1-icap-antivirus` and force-push it, so that no commit holds the EICAR literal (review finding E1, AGENTS.md rule). A squash merge into `fork/main` was the alternative; it would have lost the per-phase commits and left the commit reachable on the pushed branch.

#### 2026-12-04 12:05:02.000Z - Test stack goes into the upstream PR

The user decided that everything this FEAT's tasks produce goes into the upstream PR for now: code, tests, `src/test/docker/icap/`, the fixtures, the French documentation and this FEAT folder; anything is removed later if upstream asks. "Everything" means only the output of this FEAT's tasks: the fork-only files (`AGENTS.md`, the `.en.md` files, the other FEATs) stay out of the PR, as Task 150.130 says. Supersedes the open question of 2026-12-04 ("whether it goes into the upstream PR"). Nothing is posted upstream without the user's explicit request.

#### 2026-12-04 11:42:48.000Z - Upstream PR targets opensource

The user decided that the upstream PR targets `opensource`. CONTRIBUTING.md names `develop`, but the public repository has no such branch. Fork work for this FEAT is on `feat-1-icap-antivirus`, based on `fork/main`, and its fork PR targets `fork/main`.

#### 2026-12-04 10:15:33.000Z - Canary scan in every ICAP probe

The user chose to scan EICAR in every startup probe and re-probe of each pod (one scan per pod per `probe-interval`). An `OPTIONS` answer cannot show that c-icap has a working engine, and c-icap without engine lets every file through as clean. The cost is one small scan per pod per interval and one infection log line on the ICAP server each time. A clean canary verdict makes upload scans technical failures, so `fail-mode` decides.

#### 2026-12-04 09:25:00.000Z - c-icap next to clamd, start order part of the contract

`clamd_mod` passes the file to clamd as a path or a file descriptor, never as a stream, so c-icap must share a volume with clamd; the test stack shares the clamd Unix socket. c-icap started without a reachable clamd lets every file through as clean, so the start order and the restart rule are part of REQ-009. The `avscan` alias (no size limit, no data before the verdict) is the default service path and part of the contract.

#### 2026-12-04 09:10:50.000Z - Test stack committed, custom test signature

The user wants a real test against c-icap + ClamAV containers and a mocked ICAP for unit tests. The stack is committed in `src/test/docker/icap/` in the fork, because a stack that is only described cannot check the REQ-009 contract; whether it goes upstream stays open. A custom `.ndb` signature replaces EICAR for the format and size checks, because ClamAV matches EICAR only as an exact file. Still no Testcontainers: the stack is started with compose before the test.

#### 2026-12-03 13:47:10.000Z - AGENTS.md stays in the fork

Supersedes "AGENTS.md goes into the PR". `AGENTS.md` is in English while upstream documentation is in French, it would add an unrelated review topic to a security-sensitive PR, and choosing agent instructions is upstream's decision. The PR carries only this FEAT's folder from `.specmgr/`, not the fork-only FEATs.

#### 2026-12-03 13:42:21.000Z - AGENTS.md goes into the PR

The user decided that `AGENTS.md` is part of the upstream PR, next to `.specmgr/`. It is in English by request, unlike the other repository docs.

#### 2026-12-03 13:39:30.000Z - No new dependency, no metric label change

BlockHound, Testcontainers and failsafe are not added: a thread-name test, a JUnit assumption on `ICAP_TEST_ENDPOINT` and a Surefire `*Test` class do the same job. No tag is added to `televerse.av.*`, so existing series and dashboards keep working. Both keep the upstream review simple.

#### 2026-12-03 13:39:30.000Z - c-icap virus_scan with clamd_mod as first target

squidclamav blocks by redirecting to a page and is maintained less. `virus_scan` with `clamd_mod` talks to the same kind of clamd service the application uses today.

#### 2026-12-03 13:39:30.000Z - Verdict from statuses and headers, not from the body

Comparing bodies would keep the whole file in memory twice. The verdict uses the ICAP status, the infection headers, the encapsulated HTTP status, and whether the chunked body is complete.

#### 2026-12-03 13:33:51.000Z - FEAT numbers follow upstream issue numbers

A FEAT takes the number of its upstream issue when one exists (this FEAT was renamed from feat-3 to feat-1, after republique-et-canton-de-geneve/ge-televerse-back#1); otherwise it takes the number of its fork issue on dfch/ge-televerse-back. The two series can share a number (for example feat-1-icap-antivirus and feat-1-code-review); the slug keeps the ids unique. A reserved range for fork FEATs was rejected because upstream issue numbers would eventually reach it.

#### 2026-12-03 13:23:35.000Z - First ICAP target is ClamAV behind c-icap

The user chose ClamAV as the target. ClamAV does not speak ICAP itself, so the target stack is c-icap with a ClamAV module.

#### 2026-12-03 13:23:35.000Z - Follow upstream conventions

The work is meant for an upstream PR, so commits, comments and docs follow upstream CONTRIBUTING.md (French).

### Related PRs / Commits

- Fork branch `feat-1-icap-antivirus`, based on `fork/main`: `git log fork/main..feat-1-icap-antivirus`. Commit hashes are not listed here: the branch was rewritten once (Decisions Made, 2026-12-04 21:01) and is rewritten again when it is regrouped for the upstream PR.
- Upstream PR republique-et-canton-de-geneve/ge-televerse-back#2 (Task 150.130), from `dfch/ge-televerse-back:feat-1-icap-antivirus-upstream` into `opensource`, closes republique-et-canton-de-geneve/ge-televerse-back#1.
