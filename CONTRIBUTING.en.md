<!-- source: CONTRIBUTING.md@b9d4b9f -->
# Contributing to GE-Televerse-Back

[Français](CONTRIBUTING.md) | **English**

Thank you for your interest in this project. This document describes how to report a
problem, propose a change and submit a contribution.

GE-Televerse-Back is developed by the State of Geneva for its online forms.
The code is published under the Apache 2.0 license: external contributions are
welcome, within the limits described in the section
[Build constraints](#build-constraints-for-external-contributors).

## Code of conduct

Stay respectful and constructive in all interactions. The goal is to maintain a
welcoming environment for everyone.

## How to contribute

### Reporting a bug

> **A security flaw must not be reported through a public issue.** Follow the
> procedure described in [SECURITY.en.md](SECURITY.en.md).

- First check the existing issues to avoid duplicates.
- Use a clear and descriptive title.
- Describe the steps to reproduce, the expected behavior and the observed
  behavior.
- State the affected version (tag `vX.Y.Z`), the profile (`dev` or production) and,
  if the problem concerns the processing of a document, the input file type
  (image or PDF, single or multi-page) — **without attaching any document that
  contains personal data**.
- Attach the relevant logs. They are in `clé=valeur` format; an excerpt with the
  session `token` anonymized is usually enough.

### Proposing a change

- Open an issue that describes the use case before you write code: the functional
  scope is driven by the business (see [Contacts](README.en.md#contact--support)) and
  a change that is technically useful is not always accepted.
- Explain the expected behavior and how it fits with the existing features.
- Changes that affect the API contract (new endpoints, new error codes) must come
  with an update of `docs/api.md` and of the OpenAPI specification.

### Submitting a pull request

1. **Fork and clone the repository**

   ```bash
   git clone https://github.com/<votre-compte>/ge-televerse-back.git
   cd ge-televerse-back
   ```

2. **Create a branch from `develop`**

   `develop` is the integration branch; `main` receives only releases.

   ```bash
   git checkout develop
   git checkout -b feat/description-courte
   ```

3. **Set up the development environment**

   Prerequisites: **Java 21+** and **Maven 3.9+**. The `dev` profile starts without
   any external dependency (embedded Hazelcast, local storage, antivirus disabled).

   ```bash
   mvn spring-boot:run -Dspring-boot.run.profiles=dev
   ```

   Ghostscript (`gs`, resolved through the `PATH`) is optional in development:
   without it, the application starts, recompression is disabled and the splitting
   of multi-page PDFs falls back to PDFBox. This fallback degrades subset fonts —
   so never validate a splitting behavior without `gs`.

4. **Write the code**

   Follow the [conventions below](#code-conventions) and document what cannot be
   deduced from the code: a counter-intuitive choice deserves a comment that
   explains *why*, not *what*.

5. **Test**

   ```bash
   mvn test                                  # suite complète
   mvn test -Dtest=PdfServiceTest            # une classe
   mvn test -Dtest=PdfServiceTest#shouldConvertJpegToPdf   # une méthode
   ```

   Every bug fix must come with a test that fails without the fix.

6. **Commit and push**

   ```bash
   git commit -m "feat: description de votre changement"
   git push origin feat/description-courte
   ```

7. **Open the pull request**

   - Target `develop`, never `main`.
   - Describe the change and reference the related issue.
   - Explicitly point out any impact on the API contract, the configuration or
     the exposed metrics.

## Code conventions

### Language

French is used in commit messages, comments and documentation. Code identifiers
(classes, methods, variables) stay in English, like the rest of the Java ecosystem.

### Style

- **Models** — Java `record`s, not classes with accessors.
- **Configuration** — `@ConfigurationProperties` on records. Do not use `@Value`
  to bind a YAML list: this combination is fragile and has already broken during a
  Spring version upgrade.
- **Reactive** — all controller methods return `Mono<>` or `Flux<>`.
  No blocking I/O on the Netty event loop: CPU work (PDF conversion, OpenCV,
  Ghostscript) goes to `Schedulers.boundedElastic()`.
- **Hazelcast locks** — `IMap.lock()` is *thread-affine*: the `unlock` must come
  from the thread that took the lock. Critical sections run on a dedicated
  scheduler, not on the event loop.
- **REST base path** — `/api`, set through `spring.webflux.base-path`; do not
  repeat it in the mapping annotations.
- Match the style of the file you edit: comment density, naming, idioms.

### Commit messages

*Conventional commits* format, with an optional scope:

- `feat:` — new feature
- `fix:` — bug fix
- `perf:` — performance improvement
- `refactor:` — restructuring without a behavior change
- `docs:` — documentation
- `test:` — tests
- `build:` / `ci:` — build and integration chain
- `chore:` — maintenance

Examples from the history: `fix(pdf): découpe les PDF multi-pages via
Ghostscript`, `feat(sessions): token bucket par IP sur POST /sessions, anti-DoS`.

The message must say what the change produces, not which files it touches.

### Branches and versioning

- Git flow: `develop` → `main`. Releases are tagged `vX.Y.Z` and merged into
  `main`.
- Semantic versioning. **The version is never committed in the POM**: it is
  computed from the Git tags by the integration chain and injected through
  `-Drevision` (CI-friendly versioning, with `${revision}` and
  `flatten-maven-plugin`). Do not change `<version>` in a PR.
- Every contribution that is visible to a user or an operator must be added to
  the `Non publié` section of the [CHANGELOG](CHANGELOG.en.md), under the appropriate
  heading (`Ajouté`, `Modifié`, `Corrigé`, `Sécurité`).

## Tests

The tests are pure unit tests with Mockito, with no Spring context loaded.
Two exceptions to know about:

- `PdfServiceTest` performs real PDFBox conversions.
- The tests that depend on native libraries (OpenCV, ONNX Runtime, Ghostscript)
  disable themselves when the library is missing. A "green" test on a machine
  without these dependencies therefore proves nothing about these paths: check that
  they actually ran before you draw a conclusion.

The surefire plugin requires the Mockito agent (`-javaagent:${org.mockito:mockito-core:jar}`,
resolved by `maven-dependency-plugin:properties`). It is already configured in the POM;
if you run the tests from an IDE, make sure that it uses the surefire
configuration.

## Project structure

The package-by-package details are in the
[Project structure](README.en.md#project-structure) section of the README. In short:

- `config/` — S3 and Hazelcast clients, CORS, typed properties
- `controller/` — REST endpoints and SSE streams, global error handler
- `service/` — business logic: sessions, storage, PDF, image, antivirus
- `model/` — domain records

## Build constraints for external contributors

In accordance with point 6 ("Isolation") of the
[open source charter of the State](charte_open_source.en.md), here is what can be
reproduced outside the State's infrastructure and what cannot:

- **Maven build and tests** — reproducible, provided that the dependencies are
  resolved from Maven Central.
- **Running with the `dev` profile** — reproducible: embedded Hazelcast, no S3, no
  ClamAV, relaxed CORS.
- **Docker image build** — reproducible with the [`Dockerfile`](Dockerfile) of this
  repository, which starts from a public OpenJDK 21 image and installs Ghostscript.
  This is the development image: it is used to exercise the service in a container,
  not to produce the deployed deliverable.
- **Production image** — not reproducible: it is built by the State's integration
  chain from a hardened base image, hosted on an internal registry that cannot be
  reached from outside. This build does not live in this repository (see
  [Where the build chain lives](#where-the-build-chain-lives)).
- **Running with the production configuration** — not reproducible: it requires a
  Hazelcast cluster, a ClamAV service, S3 storage and an OIDC identity provider.

### Where the build chain lives

This repository holds **the source code, its documentation and its Maven build** — it
is the reference repository for any contribution.

The **internal integration chain** (pipeline, production image, artifact publication,
security analyses) lives in a separate, unpublished repository that references this
one as a submodule. This separation exists so that nothing that describes the State's
infrastructure — machine names, registry URLs, publication keys — ends up in a public
repository, in accordance with point 3 of the charter.

Practical consequence for a contributor: `mvn verify` and the `Dockerfile` of this
repository are all you need; the absence of a pipeline file here is not an
oversight.

## Review

Every pull request is reviewed before it is merged. The review covers behavior,
tests, impact on the API contract and security. In accordance with point 9 of the
charter, particular attention is paid to contributions that could introduce a flaw —
silent widening of an allowlist, bypass of an anti-DoS bound, addition of an
unnecessary dependency. This is not a presumption of bad faith, it is the procedure.

Expect several rounds of feedback on PRs that touch the processing of incoming files
or the access controls: this is the attack surface of the service.

## Questions

Open an issue, or write to the technical contact given in the
[Contacts](README.en.md#contact--support) section of the README.

## License

By contributing, you agree that your contributions are published under the
[Apache 2.0 license](LICENSE), like the rest of the project.
