## 9. VP05 Development view

Written for: developers, testers, release engineers.

Models: the component view `modules` (components grouped by Java package), the code-level class diagrams (section 12), the deployment views `deploy-dev` and `deploy-icap-test` (local run and test stack).

### 9.1 Concerns

- Module organization: one Maven module, base package `ch.ge.ael.geteleverse` with `config`, `controller`, `service`, `service.icap` and `model`.
- Common processing: configuration as `@ConfigurationProperties` records; models as records; errors mapped centrally in `GlobalExceptionHandler`; logging topics (`antivirus`, `pdfprocessing`, `imageprocessing`) with cleaned values; Micrometer meters `televerse.*`.
- Standardization of design: the code conventions of CONTRIBUTING.md and the repository practice (reactive only, CPU work on `boundedElastic`, Hazelcast lock on a dedicated thread, base path `/api` from configuration, comments explain why).
- Standardization of testing: JUnit 5 and Mockito unit tests; a few Spring-context tests; native-library tests skip themselves when the library or `gs` is missing; live ICAP tests against a Docker stack, required with `-Dicap.it.required=true`; recorded ICAP exchanges replayed by `FakeIcapServer`.
- Codeline: upstream `opensource` branch; fork branches from `fork/main`; Conventional Commits in French; CHANGELOG under `[Non publié]`; version from `${revision}`. The CI pipeline is in a private repository.

### 9.2 Perspectives

| Perspective | Weight | The view shows | Status |
|-------------|--------|----------------|--------|
| SE | Primary | Secure coding rules: no blocking on the event loop (CONTRIBUTING.md); no EICAR literal in the source and cleaned header values (rules of this feature). Dependency scanning and component list: Nexus IQ (SCA and SBOM) and SonarQube (SAST) in the private pipeline; dependency overrides for CVEs in `pom.xml`. Secrets: none in the repository, environment variables from the platform. Pipeline integrity and security tests in the build: in the private repository, not visible (M-13) | Partly |
| MA | Primary | Module structure: `modules` view. Dependency rules: none stated or checked for source dependencies (PR09 to PR12 not adopted). Test strategy: 9.1. Common design and processing: 9.1. Instrumentation: Micrometer meters and logging topics | Partly |
| RS | Primary | Fit of modules to teams, build capacity and cost, make or buy per module: not stated (M-09). Make or buy that is visible: ICAP client made (no library, DEC d7b79211-1839-474f-9158-6d318d8481a2); PDF, image and ML processing bought as libraries | Partly |
| PE | Secondary | Performance rules: no blocking on the event loop, CPU work on bounded schedulers (CONTRIBUTING.md); no performance tests in the repository (finding A-03) | Partly |
| CO | Secondary | Compatibility in the build: overrides for netty, logback, jackson and swagger; Hazelcast pinned; `ProductionClasspathTest` keeps Jackson 2, springdoc and log4j-api off the production classpath | Answered |
| IC | Secondary | A new developer builds and runs locally with `mvn spring-boot:run -Dspring-boot.run.profiles=dev`, without external services (embedded Hazelcast, S3 on disk, antivirus off) | Answered |
| RE | Secondary | Common rules for errors, timeouts and retries: central exception mapping; timeouts and admission limits in `application.yml`; no retries except the client's own `Retry-After` | Answered |
| FL | Secondary | Variants: Spring profiles (`dev`, `openapi-generation`), antivirus engine, Windows development (`gswin64c`) | Answered |
| LO | Secondary | Codeline on GitHub (upstream and fork); build and test environments of the State are in the private pipeline (M-13) | Partly |
