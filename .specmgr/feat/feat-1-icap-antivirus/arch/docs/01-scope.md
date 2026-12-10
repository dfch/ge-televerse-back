## 1. Scope and preconditions

This is the architecture description of the GE-Televerse backend, written against the architecture requirements of TXT d08f245d-03d4-4376-9cbd-b00d0dd93ed8 (Draft of 2026-12-09). It covers the whole backend, and in particular the ICAP antivirus engine of FEAT feat-1-icap-antivirus, which is drawn in red in the diagrams (tag `Feat-1`).

Each element, relationship and statement carries its origin: Extracted (read from the code, the configuration or the README of this repository), Inferred (concluded by the architect from those sources) or Proposed. An input that the repository does not provide is recorded as a missing input with an ID (M-nn); the full list is in section 13.

### 1.1 What is described

| Item | Value | Origin |
|------|-------|--------|
| Name | GE-Televerse backend (`ge-televerse-back`), with FEAT feat-1-icap-antivirus | Extracted |
| Version | branch `feat-1-icap-antivirus` of the fork `dfch/ge-televerse-back`, based on `upstream/opensource`; Maven version `${revision}` (default `0.0.0-LOCAL-SNAPSHOT`) | Extracted |
| Date of the baseline | 2026-12-10 | Extracted |
| Variant | Antivirus engine `clamd` (default) or `icap`; profile `dev` for local runs | Extracted |
| System class | Enterprise application, deployed as a multi-pod web service | Inferred |
| Subject | The product. One installation, the production of the State of Geneva, is described where the repository says something about it; its manifests live in a private repository | Inferred |
| Operating profile | Production | Inferred (README, Deployment) |
| Tenants | One installation serves several host applications (business forms of the State); there is no tenant separation of data beyond the session token and the size profile per origin | Inferred |
| Third-party code inside the system | None at run time (no plug-ins). Native libraries run in process (OpenCV, ONNX Runtime) and Ghostscript as a child process | Extracted |
| Safety | **Not safety relevant**: the system uploads and converts documents; it controls no physical process and emits no energy, so it endangers neither people, equipment nor the environment | Inferred |

### 1.2 Stakeholders and concerns

| Stakeholder | Main concerns | Views written for them |
|-------------|---------------|------------------------|
| Citizen (user) | Add documents from desktop or phone; privacy of the documents; availability | Context |
| Host application teams (State business forms) | The web component contract, the documentId hand-over, retrieval of the final PDF | Context, Functional |
| Front-end developers (web component, SPA; separate repository) | REST and SSE contract, error codes | Context, Functional |
| Backend developers and testers | Structure, rules, tests, concurrency, the ICAP client | Functional, Information, Concurrency, Development |
| Platform operations (Kubernetes, Hazelcast, S3, antivirus, monitoring) | Deployment, sizing, monitoring, alerting, incidents | Deployment, Operational |
| Security officer and the maintainers who receive vulnerability reports (`SECURITY.md`) | Threats and controls, disclosure | System items (section 4), every view's Security cell |
| Data protection and compliance | Personal data, retention, deletion | Information, System items |
| Maintainers of the upstream repository (`republique-et-canton-de-geneve/ge-televerse-back`) | Acceptance of FEAT feat-1, open-source charter | All |
| Sponsor and product owner | Cost, staffing, roadmap | System items |

Origin: Inferred from README, CONTRIBUTING.md, SECURITY.md and `charte_open_source.md`. No stakeholder list exists in the repository (M-01).

### 1.3 Constraints and assumptions

Constraints (Extracted): Java 21 and Spring Boot 4.1 WebFlux, reactive only, no blocking on the event loop; Hazelcast client pinned to 5.4.0; OpenCV, JavaCPP and ONNX Runtime revalidated on Linux and Windows before any bump; no Jackson 2, springdoc or log4j-api on the production classpath; the S3 client ignores proxy settings; the production image, the CI pipeline and everything that names the State's infrastructure live in a private repository (open-source charter, point 3); documentation in French with English translations in the fork.

Assumptions (Inferred): the State firewall is the single trusted edge and sets `X-Forwarded-For`; the platform runs Kubernetes with kubelet probes and Prometheus; the Hazelcast cluster, the S3 endpoint, the antivirus service and the identity provider are operated by other teams of the State.

### 1.4 Quality targets

The repository states limits, not targets. Limits (Extracted): upload ceiling 50 MB (multipart), 20 pages per session, size profiles S 5 MB, M 15 MB, L 50 MB, XL 200 MB; session TTL 5 minutes; per-pod admission 8 uploads, 8 edits, 100 merges, 100 finalizations; Ghostscript 12 workers, 15 s; antivirus scan timeout 30 s, probe every 30 s; alert when `televerse_av_available` is 0 for more than 1 minute. The README names one load figure: the thumbnail cache was introduced after a breakdown at about 4000 simultaneous users.

Not stated anywhere, recorded as missing inputs: availability target and recovery targets (M-02); response-time and throughput targets per endpoint (M-03); capacity target, number of concurrent users or sessions to support (M-04).
