## 6. VP02 Functional view

Written for: architects, backend and front-end developers, testers.

Models: the container view `containers` (telemetry excluded), the component views `components-web` and `components-antivirus` (FEAT feat-1), and the sequences `seq-icap-scan`, `seq-upload` and `seq-finalize`. The backend is one process with direct calls between its components; its source structure is in the Development view (section 9), and this view only shows the runtime responsibilities and connectors (TXT d08f245d rule of section 3.5).

### 6.1 Concerns

- Functional capabilities: create and expire sessions; receive, scan and convert uploads; edit pages (deskew, crop, white balance, rotate, undo, reset, delete, reorder); preview; finalize into one PDF; single retrieval by the host application; live events over SSE.
- Internal structure: four containers (web component, SPA, backend, Ghostscript processes) and the backend's components with their responsibilities in the element descriptions.
- Design philosophy: reactive and non-blocking (Spring WebFlux, Reactor), stateless pods with shared state (DEC ce37533b-fe47-4dc5-b14b-cbbd912c3c48), one scan before any processing (DEC 50cb5fb3-3a0d-4a24-92a1-a7237c3da791), fail-safe defaults (DEC 0d3666b3-7545-4762-9ece-2277af259692).

### 6.2 Perspectives

| Perspective | Weight | The view shows | Status |
|-------------|--------|----------------|--------|
| FS | Primary | Element per function: sessions SessionController and SessionService; upload UploadController; scan AntivirusService with ClamdScanner or IcapScanner; conversion PdfService, GhostscriptService, Image processing; storage StorageService; thumbnails ThumbnailCacheService; retrieval DocumentController. No element without a function. There is no requirement or use-case document for the base system, so the mapping is to the API endpoints of `docs/api.md`, and for FEAT feat-1 to REQ-001 to REQ-018 of its plan (M-11 for the base system) | Partly |
| CO | Primary | Connectors: in-process calls returning `Mono`/`Flux` between components; HTTPS/JSON, multipart and SSE to the SPA and the web component; Hazelcast client protocol; S3 API; clamd INSTREAM; ICAP RESPMOD/OPTIONS; process start for Ghostscript. External interfaces handled inside: `MalwareScanner` hides the antivirus protocol. Internal interfaces are not versioned (one deployable unit); no extension interfaces | Answered |
| IC | Primary, reduced | The backend offers no user interface; error codes for the SPA are listed in `docs/api.md` (for example `INFECTED_FILE`, `ANTIVIRUS_UNAVAILABLE`, `SESSION_FINALIZING`, `429` with `Retry-After`). Consistency, user help and accessibility belong to the SPA in another repository | Partly (out of repository) |
| SE | Primary | Access decided in the Security filter chain (JWT for documents, same-origin lock and CORS for the rest) and in SessionService (token). Input handling at each entry: multipart limits and extension check, content-based type routing, antivirus scan, size profile from `Origin`. No tenants, no extension code. Audit logging: not implemented; logs carry operational events only (M-12) | Partly |
| MA | Primary | Cohesion: one responsibility per component (descriptions); coupling through Java interfaces and Reactor types; no dependency cycle is visible in the component view, but no recorded check of source dependencies exists, so this is Documented only. The largest elements are SessionController and SessionService (more than 1000 lines each); their size is a maintainability risk (finding A-01) | Partly |
| FL | Primary | Expected changes and their variation points: antivirus engine (`app.antivirus.engine`, `MalwareScanner`, ICAP vendor profile); limits and size profiles (`app.limits`, `APP_SESSIONCREATE_PROFILES_*`); CORS origins; Ghostscript binary. Binding to one product: Hazelcast (client API, pinned version), AWS S3 API, Spring Boot | Answered |
| PE | Secondary | Critical path of an upload: admission, buffering, antivirus scan (up to 30 s), conversion or Ghostscript (up to 15 s), S3 write, session lock (wait up to 2 s). No time budget is stated (M-03) | Missing input (M-03) |
| RE | Secondary | Degraded modes: Ghostscript missing, so PDFBox splits; thumbnail cache miss, so the thumbnail is rebuilt; antivirus unavailable with fail-mode open, so uploads continue unscanned (an operations decision); ONNX model unavailable, so document detection is off | Answered |
