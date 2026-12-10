## 4. System items

These items concern the system as a whole (TXT d08f245d sections 3.8 and 4.10). The decisions and the adopted principles are in section 3. There is no hazard analysis: the system is not safety relevant (section 1.1).

### 4.1 Security target

| Item | Content | Origin |
|------|---------|--------|
| Assets | The documents of citizens (uploaded files, page PDFs, final PDF), which can hold personal data; the session state with the origin IP; the session tokens and documentIds; the availability of the upload service; the integrity of the antivirus verdict | Inferred |
| Security objectives | Only the host application that owns a session reads its final PDF. Only scanned files are processed or stored. Files and session data are deleted when they are no longer needed. One anonymous party cannot exhaust the service. Management interfaces are not reachable from the internet | Inferred from SECURITY.md, README |
| Protected parties | Citizens, the host applications and their owners, the State platform | Inferred |
| Assumptions | The State firewall is the only edge and sets `X-Forwarded-For`; the platform hardens nodes and runs the container as a non-root user; secrets come from the platform's secret store; the identity provider, Hazelcast, S3 and the antivirus service are operated securely by their owners | Extracted (SECURITY.md) and Inferred |

### 4.2 Threat model (public part)

The public part lists threat classes, their controls, the element that implements each control, and the evidence. Vulnerabilities that are reported under coordinated disclosure and not yet fixed are kept in a private register that is not part of the repository (`SECURITY.md`, section Signaler une vulnérabilité); this description does not name them.

| ID | Threat | Controls | Elements | Evidence |
|----|--------|----------|----------|----------|
| T01 | Malware in an uploaded file reaches processing or storage | Scan of every upload before any processing; fail-mode closed; ICAP canary probe; server-side contract of the ICAP server. An infection header decides the verdict as soon as the ICAP headers are read, whatever follows (R2-2, fixed in FEAT feat-1 Phase 170) | UploadController, AntivirusService, ClamdScanner, IcapScanner, antivirus servers | `UploadControllerTest`, `AntivirusServiceTest`, `AntivirusUploadIcapTest` (Demonstrated, live stack) |
| T02 | A crafted document exploits a parser (PDFBox, OpenCV, ONNX Runtime, Ghostscript) | Antivirus scan; type routing by content, format allow-list; Ghostscript in a child process with `-dSAFER` and a time limit; size and page limits; dependency scanning (Nexus IQ) and SAST (SonarQube) in the private pipeline | UploadController, PdfService, GhostscriptService, Ghostscript processes | Tests of the limits; pipeline reports not in the repository (Documented in SECURITY.md) |
| T03 | Denial of service by one party (large files, many sessions, many requests) | Multipart ceiling, page limit, size profiles; per-pod bulkheads; rate limit and one session per origin IP; bounded schedulers and timeouts | Admission bulkheads, Originator lock and rate limiter, StorageService | `MultipartLimitsTest`, controller tests (Demonstrated) |
| T04 | A party other than the owning host application reads the final PDF | JWT validated against the JWKS, audience `AEL.TELEVERSE`; single-use deletion; documentId format check | Security filter chain, DocumentController | `DocumentControllerTest` (Demonstrated) |
| T05 | A holder of a session token reads or changes the session | The token is a bearer secret carried in the URL and the QR code; sessions expire after 5 minutes without activity; deletion on finalization or explicit delete | SessionController, SessionService | Documented (README); the confidentiality of the token in transit relies on HTTPS at the edge |
| T06 | A foreign web page uses the API from a citizen's browser | CORS restricted to deployed origins; same-origin lock on public endpoints; the size profile comes from the browser's `Origin` | Security filter chain, SessionController | Tests of the filters (Demonstrated) |
| T07 | A spoofed client IP evades the per-IP limits | Only `X-Forwarded-For` set by the trusted edge is read; no fallback to the TCP address | Originator lock and rate limiter | Documented (README); depends on the edge assumption |
| T08 | Log injection or log flooding through client or server values | Values from the ICAP server are cleaned (no control characters, at most 256 characters) | IcapScanner, ICAP codec | ACC-006 of FEAT feat-1 (Demonstrated); other inputs: see the private register |
| T09 | Management endpoints reachable from the internet | Separate management port 9000, only health, info and prometheus exposed | Actuator endpoints | DEC c105602f-0eb8-410a-a1a8-e99ad37b000b; edge configuration not in the repository |
| T10 | Secrets leak through the repository | Secrets only through environment variables from the platform; none in the repository; procedure for leaked secrets | Configuration | SECURITY.md (Documented) |
| T11 | An ICAP server that does not scan returns everything clean | Canary probe; not-scanning state; a clean answer with the `ISTag` of a c-icap without engine is a technical failure, also with several instances behind one address (R2-1, FEAT feat-1 Phase 170); a test-stack healthcheck that requires an infected canary takes such an instance out of rotation (R2-3); documented start order and configuration of c-icap | IcapScanner, ICAP codec and vendor profile, c-icap server | `IcapNoEngineLiveTest` with two instances behind one address (Demonstrated: fails without the `ISTag` rule, passes with it); DEC 8dcb4b20-ea4b-4404-b265-b8b6ea7de618. Remaining limit: a server that stops scanning in a way its `ISTag` does not show |
| T12 | Traffic between components is read or changed inside the State network | TLS available for ICAP (`app.antivirus.icap.tls`) with certificate and host name checks; truststore for internal TLS | IcapScanner, platform | ACC-011 of FEAT feat-1 (Demonstrated); the protocol actually used to S3, Hazelcast and clamd in production is not stated (M-08) |

Residual risks and their acceptance: the repository names no owner who accepts residual risks, and no frequency for verifying the controls beyond the pipeline scans (M-06). Penetration test reports are kept out of the repository (`/docs/security/`).

### 4.3 Register of regulation and policy

| Obligation | Source | Met by | Status |
|------------|--------|--------|--------|
| Open-source charter of the State: no secrets, no infrastructure names in the public repository; code analysed by an externally accessible scan | `charte_open_source.md`, SECURITY.md | Private build repository; secrets in the platform; external scan still to be set up (SECURITY.md, Limite connue) | Partly met |
| Coordinated disclosure of vulnerabilities | SECURITY.md | Reporting channel and fix process in SECURITY.md | Met |
| Data protection law for the personal data of citizens | Not named in the repository | Deletion of session data and pages at expiry; single-use final PDF | Missing input (M-07): the applicable law, the retention periods it requires and the place of storage it requires are not stated |

### 4.4 Register of constraints

| Constraint | Kind | Owner | Origin |
|------------|------|-------|--------|
| Java 21, Spring Boot 4.1 WebFlux, reactive only | Technical | Maintainers | Extracted |
| Hazelcast client pinned to 5.4.0 | Technical, external dependency | Maintainers, Hazelcast cluster operators | Extracted |
| OpenCV, JavaCPP, ONNX Runtime revalidated on Linux and Windows before a bump | Technical | Maintainers | Extracted |
| Production classpath without Jackson 2, springdoc, log4j-api | Technical | Maintainers | Extracted |
| Production image, CI and infrastructure names in a private repository | Organisational | State platform team (OCSIN) | Extracted |
| Documentation in French, English translations in the fork | Organisational | Maintainers, fork owner | Extracted |
| External dependencies operated by other teams: Hazelcast, S3, antivirus, identity provider, Kubernetes, Prometheus | External dependency | Respective platform teams | Inferred |
| Team, budget, skills and support hours | Resources | Not stated (M-09) | — |

The suppliers and components the system is bound to are the libraries of `pom.xml` and the platform services above. A plan for the loss of one (for example the Hazelcast version pin) is not written (M-09).
