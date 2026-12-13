# AGENTS.md

Spring Boot 4.1 / WebFlux backend (Java 21, Maven) for GE-Televerse: mobile document scan upload, converted to PDF. Single Maven module, base package `ch.ge.ael.geteleverse` (`config/`, `controller/`, `service/`, `model/`). No `mvnw` in the repo, so use system `mvn` (3.9+) on Java 21, the POM's level (`mvn -v`; on a machine whose default Java is newer, set `JAVA_HOME` in `~/.mavenrc`, see `.specmgr/feat/feat-1-icap-antivirus/bin/100-160-*`).

## Commands
- Run locally (no external services needed): `mvn spring-boot:run -Dspring-boot.run.profiles=dev`
- All tests: `mvn test`. One class: `mvn test -Dtest=PdfServiceTest`. One method: `-Dtest=PdfServiceTest#method`.
- Regenerate `docs/openapi/openapi-ge-televerse.yaml`: `mvn verify -Popenapi-generation -Dopenapi-generation=true -DskipTests`. README examples with `-f public/pom.xml` are stale, so ignore that path.
- There is no lint, format or typecheck config, and no CI file in this repo.
- Version comes from `${revision}`, defaulting to `0.0.0-LOCAL-SNAPSHOT`. Never edit `<version>` in the POM.

## Language and workflow
- Commit messages, code comments and docs in the repo are written in French. Code identifiers are in English. (This file and the `.en.md` translations are in English; see "English translations".)
- Commits use Conventional Commits with an optional scope, e.g. `fix(pdf): ...`.
- Fork branches start from `fork/main` and their PRs target `fork/main`. Upstream PRs (republique-et-canton-de-geneve/ge-televerse-back) target `opensource`, from a branch based on `upstream/opensource`; CONTRIBUTING.md still names `develop`, which the public repository does not have. Never target `main`.
- User-visible changes go in `CHANGELOG.md` under `[Non publié]` (Ajouté / Modifié / Corrigé / Sécurité).
- In `.specmgr` documents, the `version` attribute of the frontmatter is the version of the specmgr schema, not of the document. Never change it; update only `updated`.
- API changes (endpoints, error codes) also update `docs/api.md`, `docs/api.en.md` and the OpenAPI spec.
- Match the comment style of the file you edit: comments explain *why*, not *what*.

## Code conventions that differ from defaults
- Models are Java `record`s. Config is `@ConfigurationProperties` on records. Do not use `@Value` for YAML lists.
- Reactive only: controllers return `Mono`/`Flux`. No blocking I/O on the Netty event loop. CPU work (PDF, OpenCV, Ghostscript) goes on `Schedulers.boundedElastic()`.
- Hazelcast `IMap.lock()` is thread-affine, so `unlock` must run on the thread that locked. Run critical sections on a dedicated scheduler, not the event loop.
- REST base path `/api` comes from `spring.webflux.base-path`. Do not repeat it in mappings.
- Sessions are stored as `HazelcastJsonValue`, not serialized objects. Hazelcast auto-config is excluded, and `HazelcastConfiguration` wires it manually (embedded in dev, client in prod).
- The S3 client deliberately ignores system and env proxy settings (`S3Configuration`). Do not "fix" this.
- SPDX header, then a blank line, in every code file we add (Java, DSL: `//`; PlantUML: `'` after `@startuml`; shell, Python, YAML, `.conf`, Dockerfile: `#`, after a shebang): `SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch` and `SPDX-License-Identifier: Apache-2.0`. A GE file we change gets `SPDX-FileCopyrightText: État de Genève` as the first line of the same header (spelling as in `NOTICE`). No header in Markdown, SVG, binary fixtures or generated files.

## Dependency gotchas (read the pom.xml comments before bumping)
- `hazelcast.version` is pinned to 5.4.0 on purpose, below the version managed by Boot. Do not align it.
- OpenCV, javacpp (1.5.11) and onnxruntime must be revalidated on both Linux and Windows before any bump. An ONNX failure is silent: `DocAlignerDocumentDetector` logs "DocAligner unavailable" and disables detection.
- netty, logback, jackson and swagger versions are overridden for CVEs. Remove an override only when Boot manages an equal or newer version.
- Jackson 2, springdoc and log4j-api must stay off the production classpath. `ProductionClasspathTest` enforces this. springdoc lives only in the `openapi-generation` profile, which excludes that test.
- Surefire needs the Mockito `-javaagent` and `@{argLine}` for JaCoCo, both already set in the POM. Do not replace `argLine` with a literal value, because that silently drops coverage.

## Tests
- Mostly pure Mockito unit tests. Exceptions that load a Spring context: `DocumentControllerTest`, `MultipartLimitsTest`, `SchedulingPoolTest`, `AntivirusWiringTest` and the `AntivirusUploadIcap*Test` classes.
- ICAP engine: unit tests use the in-process `testutil/FakeIcapServer`, which replays exchanges recorded on c-icap (`src/test/resources/fixtures/icap/`, re-record with `src/test/docker/icap/record-fixtures.sh`). `IcapScannerLiveTest`, `IcapNoEngineLiveTest` and `AntivirusUploadIcapTest` need the real stack of `src/test/docker/icap/` and the variables `ICAP_TEST_ENDPOINT` / `ICAP_TEST_NO_ENGINE_ENDPOINT`; without them they are skipped. Run them with `-Dicap.it.required=true`, which fails instead of skipping, and check the Surefire report: a skipped run proves nothing about the ICAP path.
- Never commit an EICAR file or an EICAR literal (javac folds split literals into one constant): use `EicarCanary.bytes()` or the test signature `Televerse.Test.IcapMarker`.
- OpenCV, ONNX and Ghostscript tests skip themselves when the native library or `gs` is missing (see `testutil/NativeProbes`). A green run without them proves nothing about those paths, so check that they actually ran.
- Never validate PDF splitting without a real `gs` on PATH. The PDFBox fallback corrupts subset fonts. `PdfServiceTest` does real PDFBox conversions.
- Validate Ghostscript changes by rendering, not by output size. The presets flatten transparency, so the service forces `-dColorConversionStrategy=/LeaveColorUnchanged`. See `src/test/resources/fixtures/README.md`.

## Runtime and config
- `dev` profile: embedded Hazelcast, S3 faked on disk (`~/.ge-televerse/s3-dev/`), antivirus off, originator lock off, permissive CORS.
- `app.antivirus.engine` is `clamd` (default) or `icap`. `app.antivirus.host`, `.port` and `.max-stream-size` apply to clamd only. `app.antivirus.max-stream-size` must be >= `app.limits.multipart-ceiling` (and match clamd `StreamMaxLength`), or clamd silently truncates the stream; a lower value is logged as an ERROR at startup.
- With `engine=icap`, the ICAP server must follow the contract in `src/test/docker/icap/README.md` (c-icap started after clamd, shared socket, `avscan` path, `ScanFileTypes`, `AlertExceedsMax yes`), or files pass unscanned. Each probe also scans EICAR (canary): a clean answer makes uploads fail as unavailable, and so does a pod that has not seen an infected canary yet. Do not remove the canary. A c-icap without engine is refused at its first answer by its `ISTag` (`CIcapClamavProfile.NO_ENGINE_ISTAG`, the MD5 of an empty engine list, fixed at c-icap start), with one or several instances behind the address. Do not replace this with a check against the canary's `ISTag`: c-icap fixes its `ISTag` at start from the daily signature version, so healthy replicas differ. Other ways of not scanning are seen only at the next probe: with one instance behind the address, up to `probe-interval` plus the probe duration (at most 2 × `timeout`), and only for files that fit in the preview; larger files fail (c-icap profile: a clean answer right after the preview with no `100 Continue` is a failure). With several instances that bound does not hold; the canary healthcheck of `src/test/docker/icap/compose.yaml` (readiness and liveness) is the protection. Each of these failures sets the "not scanning" state, so the pod then refuses every upload until an infected canary.
- `APP_CORS_ALLOWED_ORIGINS` and the indexed `APP_SESSIONCREATE_PROFILES_N_SUFFIX/PROFILE` variables replace the YAML list. Indexes must start at 0 with no gaps, or the app fails to start.
- Actuator runs on a separate port, 9000.
- The production image and CI pipeline live in a separate private repo. The `Dockerfile` here is dev-only. `src/test/docker/icap/` is test-only Docker material (c-icap + ClamAV); its README explains the workaround for the host's clamd AppArmor profile under rootless Docker.

## English translations (fork only)
- The French docs are the reference. Seven have an English translation next to them, `<name>.en.md`: `README.md`, `docs/api.md`, `CONTRIBUTING.md`, `SECURITY.md`, `CHANGELOG.md`, `charte_open_source.md`, `src/test/resources/fixtures/README.md`. Plan and glossary: `.specmgr/feat/feat-2-docs-en/`.
- Line 1 of each `.en.md` file names its source and the `upstream/opensource` commit it matches, e.g. `<!-- source: docs/api.md@b9d4b9f -->`. Never put a fork commit there: fork commits are rewritten when the fork is regrouped onto upstream.
- A fork commit that changes one of these French files updates its `.en.md` file in the same commit and leaves line 1 unchanged.
- Upstream check, after each upstream sync. It lists the upstream commits not yet translated:
  ```bash
  for en in $(git ls-files '*.en.md'); do
    read -r src sha < <(sed -nE '1s/^<!-- source: ([^@]+)@([0-9a-f]+) -->$/\1 \2/p' "$en")
    [ -n "$src" ] && git log --oneline "$sha..upstream/opensource" -- "$src" | sed "s|^|$en: |"
  done
  ```
  For each file listed, translate `git diff <sha> upstream/opensource -- <source>`, then set line 1 to `git rev-parse --short upstream/opensource`. If the fork had already translated that change, only update line 1.
- Fork check, before merging a fork branch that changes one of these French files: `git diff upstream/opensource HEAD -- <source>` shows the French changes not yet upstream. Each of them must be in the `.en.md` file.
- After a translation update, run `lychee --offline --include-fragments` on the changed `.en.md` files. The only accepted error is the `https://…` in a quoted log message in `README.en.md`.
- Translate faithfully, with the glossary. Code, identifiers, inline code, commit-message examples, and UI or log strings quoted from the application stay as they are. Links point to the `.en.md` files.
