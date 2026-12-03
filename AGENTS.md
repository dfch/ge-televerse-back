# AGENTS.md

Spring Boot 4.1 / WebFlux backend (Java 21, Maven) for GE-Televerse: mobile document scan upload, converted to PDF. Single Maven module, base package `ch.ge.ael.geteleverse` (`config/`, `controller/`, `service/`, `model/`). No `mvnw` in the repo, so use system `mvn` (3.9+).

## Commands
- Run locally (no external services needed): `mvn spring-boot:run -Dspring-boot.run.profiles=dev`
- All tests: `mvn test`. One class: `mvn test -Dtest=PdfServiceTest`. One method: `-Dtest=PdfServiceTest#method`.
- Regenerate `docs/openapi/openapi-ge-televerse.yaml`: `mvn verify -Popenapi-generation -Dopenapi-generation=true -DskipTests`. README examples with `-f public/pom.xml` are stale, so ignore that path.
- There is no lint, format or typecheck config, and no CI file in this repo.
- Version comes from `${revision}`, defaulting to `0.0.0-LOCAL-SNAPSHOT`. Never edit `<version>` in the POM.

## Language and workflow
- Commit messages, code comments and docs in the repo are written in French. Code identifiers are in English. (This file is in English by request.)
- Commits use Conventional Commits with an optional scope, e.g. `fix(pdf): ...`.
- Branch from `develop` and target PRs at `develop`, never `main`.
- User-visible changes go in `CHANGELOG.md` under `[Non publié]` (Ajouté / Modifié / Corrigé / Sécurité).
- API changes (endpoints, error codes) also update `docs/api.md` and the OpenAPI spec.
- Match the comment style of the file you edit: comments explain *why*, not *what*.

## Code conventions that differ from defaults
- Models are Java `record`s. Config is `@ConfigurationProperties` on records. Do not use `@Value` for YAML lists.
- Reactive only: controllers return `Mono`/`Flux`. No blocking I/O on the Netty event loop. CPU work (PDF, OpenCV, Ghostscript) goes on `Schedulers.boundedElastic()`.
- Hazelcast `IMap.lock()` is thread-affine, so `unlock` must run on the thread that locked. Run critical sections on a dedicated scheduler, not the event loop.
- REST base path `/api` comes from `spring.webflux.base-path`. Do not repeat it in mappings.
- Sessions are stored as `HazelcastJsonValue`, not serialized objects. Hazelcast auto-config is excluded, and `HazelcastConfiguration` wires it manually (embedded in dev, client in prod).
- The S3 client deliberately ignores system and env proxy settings (`S3Configuration`). Do not "fix" this.

## Dependency gotchas (read the pom.xml comments before bumping)
- `hazelcast.version` is pinned to 5.4.0 on purpose, below the version managed by Boot. Do not align it.
- OpenCV, javacpp (1.5.11) and onnxruntime must be revalidated on both Linux and Windows before any bump. An ONNX failure is silent: `DocAlignerDocumentDetector` logs "DocAligner unavailable" and disables detection.
- netty, logback, jackson and swagger versions are overridden for CVEs. Remove an override only when Boot manages an equal or newer version.
- Jackson 2, springdoc and log4j-api must stay off the production classpath. `ProductionClasspathTest` enforces this. springdoc lives only in the `openapi-generation` profile, which excludes that test.
- Surefire needs the Mockito `-javaagent` and `@{argLine}` for JaCoCo, both already set in the POM. Do not replace `argLine` with a literal value, because that silently drops coverage.

## Tests
- Mostly pure Mockito unit tests. Exceptions that load a Spring context: `DocumentControllerTest`, `MultipartLimitsTest` and `SchedulingPoolTest`.
- OpenCV, ONNX and Ghostscript tests skip themselves when the native library or `gs` is missing (see `testutil/NativeProbes`). A green run without them proves nothing about those paths, so check that they actually ran.
- Never validate PDF splitting without a real `gs` on PATH. The PDFBox fallback corrupts subset fonts. `PdfServiceTest` does real PDFBox conversions.
- Validate Ghostscript changes by rendering, not by output size. The presets flatten transparency, so the service forces `-dColorConversionStrategy=/LeaveColorUnchanged`. See `src/test/resources/fixtures/README.md`.

## Runtime and config
- `dev` profile: embedded Hazelcast, S3 faked on disk (`~/.ge-televerse/s3-dev/`), antivirus off, originator lock off, permissive CORS.
- `app.antivirus.max-stream-size` must be >= `app.limits.multipart-ceiling` (and match clamd `StreamMaxLength`), or clamd silently truncates the stream.
- `APP_CORS_ALLOWED_ORIGINS` and the indexed `APP_SESSIONCREATE_PROFILES_N_SUFFIX/PROFILE` variables replace the YAML list. Indexes must start at 0 with no gaps, or the app fails to start.
- Actuator runs on a separate port, 9000.
- The production image and CI pipeline live in a separate private repo. The `Dockerfile` here is dev-only.
