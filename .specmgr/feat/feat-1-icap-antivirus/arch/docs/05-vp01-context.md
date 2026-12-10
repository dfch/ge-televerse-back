## 5. VP01 Context view

Written for: all stakeholders, in particular the host application teams, the front-end developers, the platform operations and the security officer.

Models: the system context view `context` (persons, the GE-Televerse system and the external systems), the interface catalogue view `interfaces` (each external interface with protocol and endpoint), and the interaction scenarios `seq-upload` and `seq-finalize`.

### 5.1 Concerns

- Scope and responsibilities: GE-Televerse lets a citizen add documents to a host application's form from a desktop or a phone, scans and converts them to one PDF, and hands the PDF to the host application. It does not store documents beyond the session and the single retrieval. Out of scope: the business forms, identity of citizens (anonymous), long-term archiving.
- External entities: the citizen; host applications; the identity provider; the Hazelcast cluster; S3; the antivirus servers (ClamAV service, c-icap with its clamd); Kubernetes; Prometheus; the platform operator. The web component and the SPA belong to the system but to another repository.
- Impact on the environment: load on the shared antivirus service and on S3 (the thumbnail cache was introduced to remove thumbnail traffic from S3); one infection log line per pod and probe interval on the ICAP server (the canary).

### 5.2 Perspectives

| Perspective | Weight | The view shows | Status |
|-------------|--------|----------------|--------|
| FS | Primary | Functions of the system: sessions, upload, scan, conversion, page edits, finalization, single retrieval. External functions: identity (IdP), storage (S3), shared state (Hazelcast), malware detection (antivirus servers), form logic (host applications). Responsibilities per external entity are in the element descriptions of `context`. Impact: see 5.1 | Answered |
| CO | Primary | Interface catalogue in `interfaces`: partner, direction, protocol and endpoint for each relationship; REST and SSE contract in `docs/openapi/openapi-ge-televerse.yaml` and `docs/api.md`; ICAP server-side contract in `src/test/docker/icap/README.md`. Owner and versioning of each interface: the REST API is owned by this repository and versioned with it; the other interfaces are owned by their platform teams; no versioning policy for the REST API is stated (M-10) | Partly |
| SE | Primary | Trusted entities: the State firewall (sets `X-Forwarded-For`), the identity provider (signing keys), the platform services. Untrusted: the citizen's browser and everything from the internet. Authentication: none for the citizen (bearer session token); OIDC JWT for host applications; S3 credentials from the platform. Reachable from the internet: the business port through the firewall only. Data crossing the boundary: documents with personal data (in), the final PDF (out to the host). Relationships that cross the trust boundary carry `trust.boundary.crossing` | Answered |
| PE | Secondary | Agreed load, volume and response time per external interface: not stated (M-03). Known limits: upload 50 MB, antivirus scan 30 s, ICAP connect 5 s | Missing input (M-03) |
| IC | Secondary | User groups at the boundary: citizens (through the SPA), host application teams (through the web component and the retrieval API), platform operators (through monitoring), the antivirus server as a non-human partner | Answered |
| RE | Secondary | Availability offered by Hazelcast, S3, the antivirus service and the IdP, and the availability the system assumes: not stated (M-02). The README names the antivirus as an availability dependency (fail-mode closed) | Missing input (M-02) |
| FL | Secondary | Expected change: the antivirus product or protocol (shielded by `MalwareScanner`, engine `clamd` or `icap`, vendor profile for ICAP); the S3 endpoint (shielded by the AWS SDK); the identity provider (JWKS and issuer by configuration) | Answered |
| LO | Secondary | Users anywhere on the internet, over HTTPS to the State firewall; all external systems inside the State network (Inferred) | Answered |
