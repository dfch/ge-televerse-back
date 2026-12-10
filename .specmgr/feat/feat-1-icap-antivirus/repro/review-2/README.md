# Reproductions of the second ICAP review (Phase 170)

Scratch programs written by the reviewer of 2026-12-10 against commit 4d1211a. They call the classes of the application (`target/classes`) and the test helpers (`target/test-classes`: `FakeIcapServer`, `IcapFixtures`). They hold no EICAR literal: detection uses the test signature of the stack or the fixtures.

Run: `run.sh <class> [args]` from any directory. It compiles into `target/icap-review-2/` (ignored by git). `ReplicaProbe` and `Ipv6Host` need the ICAP test stack with the no-engine profile:

```bash
docker compose -f src/test/docker/icap/compose.yaml up -d --build --wait
# Since Task 170.130 the no-engine c-icap is reported unhealthy on purpose: start it without --wait.
docker compose -f src/test/docker/icap/compose.yaml --profile no-engine up -d c-icap-no-engine
.specmgr/feat/feat-1-icap-antivirus/repro/review-2/run.sh ch.ge.ael.geteleverse.service.ReplicaProbe 42
docker compose -f src/test/docker/icap/compose.yaml --profile no-engine down -v
```

| Program | Finding (plan, Phase 170) | What it shows |
|---------|---------------------------|---------------|
| `ch/ge/ael/geteleverse/service/ReplicaProbe.java` | R2-1 | A relay that sends each connection at random to c-icap with engine (1344) or without (1345), the real `AntivirusService` and `IcapScanner` with fail-mode closed, 12 re-probe rounds of 5 small and 1 large marked PDF. Result at 4d1211a: 14 infected files accepted in 8 of 12 intervals. Argument: random seed (default 42) |
| `istag-options.py` | R2-1 | Prints the `ISTag` of the two test instances: the engine-less one answers `CI0001-1B2M2Y8AsgTpgAmY7PhCfgAA` (base64 of the MD5 of an empty string) |
| `InfectedLost.java` | R2-2 | `FakeIcapServer` answers `200` with `X-Infection-Found` followed by a malformed part (over-long chunk, close inside the encapsulated headers, unreadable encapsulated status line, stray CRLF CRLF); with fail-mode open the upload is accepted. The well-formed control gives `422` |
| `ParserProbe.java` | R2-2, R2-4 | Parser and verdict level: A2 (infection lost by a stray CRLF CRLF), A4 and A5 (`204` with an infection header is clean), and other edge cases |
| `Ipv6Host.java` | R2-6 | `host=::1` sends `icap://::1:PORT/...` and `Host: ::1:PORT`; the probe stays DOWN. `[::1]` works |
| `TlsHang.java` | none (sound) | A TLS handshake that never completes is closed when the probe timeout fires |
| `fulltest-4d1211a.log` | — | Full suite at 4d1211a with the stack and `-Dicap.it.required=true`: 703 tests, 0 failures, 0 skipped |
| `fulltest-phase170.log` | — | Full suite after Phase 170 (R2-2 to R2-7; R2-1 open) with the stack and `-Dicap.it.required=true`: 719 tests, 0 failures, 1 skipped (the R2-1 live test, disabled until Task 170.110 is decided) |
| `r21-live-without-C.log`, `r21-live-with-C.log` | R2-1 | `IcapNoEngineLiveTest` with the rule of the engine-less `ISTag` forced off (5 marked files accepted, failure), then with it (passes) |
| `fulltest-phase170-final.log` | — | Full suite after Phase 170 with the stack and `-Dicap.it.required=true`: 722 tests, 0 failures, 0 skipped. `ReplicaProbe` seed 42 then accepts no marked file |

Finding R2-3 (healthcheck) was observed with `docker inspect` (the no-engine c-icap reported `healthy` while it answers `204` to the canary); R2-5 and R2-7 were read in the code.
