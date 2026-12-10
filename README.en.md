<!-- source: README.md@b9d4b9f -->
# GE-Televerse-Back

[Français](README.md) | **English**

Backend of the GE-Televerse component: a service for uploading documents by mobile scan, for the online forms of the State of Geneva.

## How it works

GE-Televerse lets a user scan a paper document with their phone and attach it directly to an online form open on their computer. The flow is as follows:

1. The host application embeds a **web component** (button). On click, the component opens an empty popup **synchronously** (outside the user gesture, the browser would block it), then **itself calls `POST /api/sessions` from the host page**.
2. So it is the browser that stamps the **real `Origin` of the form** on the session creation. The user cannot forge it, and it governs the size profile on the server side. The web component then redirects the popup to the **GE-Televerse SPA**, passing it the token it received (`?token=…`).
3. The SPA shows the **QR code** that points to the returned `uploadUrl`.
4. The user scans the QR code with their phone, which opens the mobile upload page.
5. The user takes photos or selects files; these are sent to the backend.
6. The backend **scans the file with the antivirus** (ClamAV, through the native clamd protocol or behind an ICAP server), then **converts it to PDF** (resizing, compression, and Ghostscript recompression and splitting of multi-page PDFs), stores each page in **S3** and notifies the SPA in real time via **Server-Sent Events (SSE)**.
7. The user goes back to the desktop SPA to review, reorder, edit (rotation, white balance, perspective correction) and finalize the session.
8. The SPA passes the `documentId` of the final PDF to the web component via **`window.postMessage()`**, which emits a DOM event to the host application.
9. The host application retrieves the PDF via **`GET /api/documents/{documentId}`**, presenting an **OIDC JWT** (audience `AEL.TELEVERSE`). This call is *one-shot*: the PDF is deleted from S3 as soon as the response has been sent successfully.

> **Who creates the session.** The **web component, on the host page**, not the SPA. This placement is deliberate: creation is the only point where the `Origin` of the business form is visible, and the size profile is derived from it (see [Create a session](#create-a-session)). The SPA, opened on the `televerser.<env>` domain, would only see its own `Origin` and could no longer tell the forms apart.

## Architecture

```mermaid
flowchart TB
    subgraph journeys["User journeys"]
        direction LR

        subgraph primary["Main journey — Host application"]
            direction TB
            host["Host application<br/>(business form)"]
            wc["WebComponent<br/>(button)"]
            spa["GE-Televerse SPA<br/>(popup)"]

            host -->|"opens the popup<br/>with ?token=…"| wc
            wc -->|"display"| spa
            spa -.->|"EVENT · postMessage(documentId)"| wc
        end

        subgraph secondary["Secondary journey — Mobile"]
            direction TB
            mobile["Mobile"]
            scan["QR code scan"]
            upload["Document upload"]

            mobile -->|"①"| scan
            scan -->|"② opens the journey<br/>with the token"| upload
        end
    end

    subgraph platform["GE-Televerse platform"]
        direction LR

        subgraph backend["Backend — Spring Boot WebFlux<br/>(N pods)"]
            direction TB
            api["REST API + SSE"]
            gs["Ghostscript<br/>(subprocess)"]
        end

        subgraph storage["Data services"]
            direction TB
            hz[("Hazelcast<br/>sessions · originators<br/>thumbnails · uploads")]
            s3[("S3<br/>PDF per page<br/>final composite PDF")]
        end

        clamav[("ClamAV antivirus<br/>clamd INSTREAM or ICAP<br/>(2 replicas)")]
    end

    %% Flux du parcours principal
    wc -->|"① SYNC · POST /api/sessions<br/>Origin = host form"| api
    host -->|"⑤ SYNC · GET /api/documents/{id}<br/>+ OIDC JWT"| api
    spa <-->|"SSE · progress<br/>and events"| api

    %% Flux secondaire mobile
    upload -.->|"SYNC · POST /api/upload/{token}"| api

    %% Services backend
    api -->|"SYNC · scan of each upload"| clamav
    api -->|"SYNC · read / write"| hz
    api -->|"SYNC · file storage"| s3
    api -.->|"ASYNC · PDF recompression<br/>and splitting"| gs

    classDef client fill:#eef2ff,stroke:#818cf8,stroke-width:2px,color:#1e1b4b;
    classDef app fill:#f0fdfa,stroke:#2dd4bf,stroke-width:2px,color:#134e4a;
    classDef backend fill:#f5f3ff,stroke:#a78bfa,stroke-width:2px,color:#3b0764;
    classDef storage fill:#fff7ed,stroke:#fb923c,stroke-width:2px,color:#7c2d12;
    classDef security fill:#fef2f2,stroke:#f87171,stroke-width:2px,color:#7f1d1d;
    classDef secondaryNode fill:#fefce8,stroke:#facc15,stroke-width:2px,color:#713f12;

    class host,wc client;
    class spa app;
    class mobile,scan,upload secondaryNode;
    class api,gs backend;
    class hz,s3 storage;
    class clamav security;
```

The two calls that do not come from the SPA are the ones that carry the identity of the host application:

- **① `POST /api/sessions`**: sent by the **webcomponent**, from the host page. This is the call that carries the `Origin` of the business form.
- **⑤ `GET /api/documents/{documentId}`**: sent by the **host application** with its OIDC JWT, after it receives the `documentId` at ④.

### Multi-pod distribution

The backend runs behind a load balancer **without session affinity**, on several pods. Two consequences drive the whole state architecture: the SSE connection lives on **one** pod while the phone's upload can arrive on **any other**, and the local disk of a pod is never readable by its neighbors. Everything that must survive a change of pod therefore goes through **Hazelcast** (client in prod, embedded instance in dev).

Four distributed structures, each for a distinct role:

| Structure | Name | Content | Role |
|---|---|---|---|
| `IMap` | `televerse-sessions` | `HazelcastJsonValue` | Session state (pages, quotas, TTL) |
| `IMap` | `televerse-originators` | `OriginatorBinding` | "One session per origin IP" lock |
| `IMap` | `televerse-thumbnails` | `byte[]` | Cache of page thumbnails |
| `ITopic` | `televerse-uploads` | `UploadEvent` | Cross-pod fan-out of SSE events |

**`televerse-sessions`: the session state.** Sessions are stored as `HazelcastJsonValue`, not as serialized objects: so no application class needs to be deployed on the classpath of the cluster members. Concurrent mutations (attach a page, reorder, edit) go through `IMap.lock(token)`, which serializes them cluster-wide. On the Hazelcast side this lock is **thread-affine** (the `unlock` must come from the thread that took the lock), hence the critical section runs on a dedicated `Schedulers.boundedElastic()` rather than on the Netty event loop. An `entryExpired` / `entryEvicted` listener catches sessions that die silently (tab killed without `DELETE`) to purge their S3 pages: without it, the list of keys would disappear with the entry and the objects would stay orphaned.

**`televerse-originators`: the per-workstation lock.** `POST /api/sessions` extracts the origin IP from the `X-Forwarded-For` header set by the State firewall (single trusted edge; no fallback to the TCP IP, which would be the firewall's) and binds it to the session via `putIfAbsent(ip, binding, ttl)`, atomic cluster-wide, serialized by the partition owner. A second creation from the same IP gets a `409 ORIGINATOR_HAS_ACTIVE_SESSION` as long as the first one is not finalized, deleted or expired. The TTL of the binding is aligned with that of the session, and a failure to write the session compensates by deleting the binding; otherwise the IP would stay blocked with no associated session.

**`televerse-thumbnails`: a cache, not a source of truth.** Thumbnails (120 px, ~8 KB) are the most-read object of the flow: one request per page each time the list opens, for content that does not outlive the session. Serving them from S3 loaded the link to the object storage with traffic unrelated to the value delivered (the composite PDF), and it is this traffic that broke down at around 4000 simultaneous users: cut sockets, suspicious 404s. Hazelcast was already on the critical path for session state: putting the thumbnails there adds no dependency, and the distributed `IMap` guarantees that a thumbnail written by the pod that received the upload stays readable by the pod that serves the next request. Since every thumbnail can be rebuilt from the page's PDF (which stays on S3), a cache miss (TTL, eviction, unreachable cluster) costs a regeneration, never an error.

**`televerse-uploads`: the SSE fan-out.** When an upload arrives on pod B, the event is published on the topic; pod A, which holds the browser's SSE sink, receives it and pushes it. Each pod only reacts to the tokens for which it actually holds a sink.

> **Map configuration: on the cluster side, not the application side.** A Hazelcast client cannot declare a `map` (`getConfig()` throws `UnsupportedOperationException` in client mode). The `backup-count` and the eviction of `televerse-thumbnails` must therefore be set on the cluster **members**; see the comment at the top of `hazelcast-client.yaml`, which holds the block to copy. Without it the cache still works (Hazelcast defaults: `backup-count: 1`, no eviction), but the footprint doubles and nothing bounds growth under a peak. The per-entry TTL, for its part, is set at write time by `ThumbnailCacheService` and depends on no cluster configuration.

### Antivirus

Every upload is scanned before any processing: `UploadController` calls `AntivirusService.scan(...)` right after buffering the file, **before** the image/PDF branch, so there is a single scan per upload, whatever the type. An infected file is rejected with `422 INFECTED_FILE` and never reaches S3.

**Two engines**, chosen by `app.antivirus.engine`: `clamd` (default) speaks ClamAV's native protocol; `icap` goes through an ICAP server (RFC 3507), for example c-icap in front of ClamAV. `AntivirusService` keeps the policy common to both (fail-mode, scan timeout, metrics, probe); the protocol is in `ClamdScanner` or `IcapScanner`. An unknown `engine` value stops the startup.

**Fail-mode.** A scan that fails for a *technical* reason (engine unreachable, timeout, protocol error) is decided by `app.antivirus.fail-mode`:

| Mode | Behavior | Use |
|---|---|---|
| `closed` (prod default) | `503 ANTIVIRUS_UNAVAILABLE` | Refuse rather than store an unscanned file |
| `open` | Error logged + upload accepted | Controlled degradation, an operations decision |

**A confirmed infection stays blocked in both modes**: the fail-mode only decides on unavailability, never on a positive verdict.

**Probe.** A probe at startup initializes the availability state, then a `@Scheduled` task repeats it every `app.antivirus.probe-interval` and feeds the `televerse.av.available` gauge (0/1), enough to alert on a down engine without waiting for the next upload. The probe is bounded by `app.antivirus.timeout`; with the `icap` engine, each step is (the `OPTIONS`, then the canary), so at most twice that value.

In dev, `app.antivirus.enabled: false` makes `scan(...)` a no-op.

#### `clamd` engine

**Shared service, not a sidecar.** ClamAV is deployed as a separate service (`clamav-svc`, 2 replicas for HA) and not as an adjacent container in each application pod. The signature database takes several hundred MB of resident memory: replicating it per pod cost ~30 GB of RAM on the cluster. The backend speaks the native TCP **INSTREAM** protocol of `clamd` (port 3310): no shared volume, no intermediate disk write, the stream is pushed from memory.

The probe is a PING. Two pitfalls are handled there:

- The `clamav-client` library exposes **no connect-timeout**. A firewall that blackholes SYNs (no RST) would freeze the thread until the system TCP timeout, ~75 s. Each PING is therefore wrapped in a `CompletableFuture` bounded by `app.antivirus.timeout`.
- The library **freezes the resolved IP** in an `InetSocketAddress` at construction and never queries DNS again. A clamd pod that comes back on a new endpoint would leave the client stuck on the old one. The `ClamavClient` is therefore **recreated on each failed re-probe**, which forces a new resolution.

`app.antivirus.max-stream-size` (60 MB) must stay **≥ `app.limits.multipart-ceiling`** (50 MB) and be aligned with `StreamMaxLength` in `clamd.conf`: below it, clamd silently truncates the stream and returns a false negative. The client does not push this value to the daemon; it is a configuration contract to keep on both sides. At startup, a value below the ceiling is logged as an error, without blocking the startup.

#### `icap` engine

The ICAP client is non-blocking (Reactor Netty), with no added dependency. Each upload goes in a `RESPMOD` with `Allow: 204`; the encapsulated HTTP message is synthetic and does not contain the file name. The client opens a new connection for each request: the host name is resolved again once the DNS TTL has expired. TLS is available (`app.antivirus.icap.tls`), with the certificate checked against the SSL bundle and the host name checked.

- **Verdict**: `200` or `204` with an infection header (`X-Infection-Found`, `X-Violations-Found`, `X-Virus-ID`) → infected, as soon as the ICAP headers are read, whatever the rest of the response holds; `204` without such a header → clean; `200` whose encapsulated HTTP status is not `200` (`403` block page) → infected; a `200` with a truncated body, any other status, a timeout or a protocol error → technical failure, decided by the fail-mode. The verdict never compares bodies.
- **Probe**: `OPTIONS`; the client keeps `Preview`, `ISTag`, `Options-TTL` and `Max-Connections` for the following scans. A `Max-Size` value below the upload ceiling is logged as an error, a `Max-Connections` below `app.admission.upload.max-concurrent` or an `Options-TTL` below `probe-interval` as a warning.
- **Canary probe**: after the `OPTIONS`, each probe scans the EICAR string and succeeds only if it comes back infected. A c-icap started while clamd was unreachable still answers `OPTIONS`, and returns `204` (clean) for everything until it is restarted. As long as no canary has come back infected since the pod started, and after a clean canary, uploads are refused as a technical failure until the next infected canary; a pod started while the ICAP server was unreachable therefore scans only from its first successful probe, at most `probe-interval` after the server is back. **ISTag without engine** (c-icap profile): c-icap computes its `ISTag` once, when it starts, from the versions of its engines; without engine it is always `CI0001-1B2M2Y8AsgTpgAmY7PhCfgAA`. A clean answer that carries this `ISTag` is a technical failure and has the same effect as a clean canary: the pod then refuses every upload until the next infected canary. This also holds when several c-icap instances are behind the same address, where the canary sees one instance per probe. **Limit**: a server that stops scanning in another way, which the `ISTag` does not show, returns everything as clean until the next probe of each pod. With a single instance behind the address, this is at most `probe-interval` (30 s by default) plus the duration of the probe (at most twice `app.antivirus.timeout`), and only for the files that fit in the preview announced by the server (1024 bytes for c-icap): with its engine, c-icap always asks for the rest of a larger file with a `100 Continue` before its verdict, so a clean verdict given right after the preview is refused as a failure, with the same effect as a clean canary. With several instances, this bound does not hold: an infected canary from another instance opens scanning again. The server-side contract (start order, readiness and liveness probe that scans the canary) prevents these cases; a shorter `probe-interval` narrows the window, at the cost of a more frequent canary scan. The canary costs one small scan per pod and per `probe-interval`, which the ICAP server logs as an infection: do not alert on those lines.
- **Log**: an infection is logged with the `ISTag` of the response (signature version). Values received from the server are cleaned (control characters removed, at most 256 characters).

**Server-side contract.** A file that ICAP does not scan comes back as clean: too large, type not selected, engine missing. The server must therefore follow the contract described in [`src/test/docker/icap/README.md`](src/test/docker/icap/README.md): c-icap started after clamd and restarted if clamd was missing when it started, with a readiness and liveness probe that scans the EICAR canary (an `OPTIONS` is not enough), socket shared with clamd (the `clamd_mod` module hands the file to clamd as a descriptor, never as a stream: c-icap runs next to clamd, not against the `clamav-svc` service), an `avscan` path without size limit, `ScanFileTypes` covering every format, `PassOnError off`, and on the clamd side `MaxFileSize` / `MaxScanSize` at least the upload ceiling with `AlertExceedsMax yes`. `StreamMaxLength` plays no part on this path.

> **Testing with EICAR.** ClamAV detects the EICAR string only at the start of a file (followed at most by whitespace) or as an extracted member (archive entry, PDF stream, compressed or not). Appended after other bytes, at the end of an image for example, it is not detected: this is not a scan failure. To check that a file is scanned to the end and in every format, the test stack uses a dedicated signature (`Televerse.Test.IcapMarker`, see [`src/test/docker/icap/README.md`](src/test/docker/icap/README.md)).

## Tech stack

| Component | Technology |
|---|---|
| Runtime | Java 21, Spring Boot 4.0, WebFlux (Netty) |
| Security | Spring Security WebFlux + OAuth2/JWT (OIDC) Resource Server for the retrieval proxy |
| Storage | S3 (internal, MinIO-compatible) via the async AWS SDK |
| Cache / distribution | Hazelcast 5.4 (client in production, embedded in dev): sessions, originator lock, thumbnail cache, SSE topic |
| PDF conversion | Apache PDFBox 3.x, Ghostscript (subprocess) for recompression and splitting |
| Antivirus | ClamAV: shared service `clamav-svc`, native TCP INSTREAM protocol (port 3310), or an ICAP server (RFC 3507, for example c-icap + ClamAV) |
| Image processing | OpenCV 4.10 via bytedeco/javacpp-presets (white balance, perspective correction) |
| Document detection | ONNX Runtime 1.20 + DocAligner model (DocsaidLab, Apache 2.0): 4-corner heatmap |
| Monitoring | Actuator, Micrometer, Prometheus |
| API documentation | Springdoc OpenAPI 3.1 (auto-generated) |

## REST API

### Create a session

```
POST /api/sessions[?force=true]
Content-Type: application/json

{
  "sizeProfile": "M"
}
```

Called by the **web component from the host page** (see [How it works](#how-it-works)), never by the SPA: this is what makes the `Origin` of the business form visible to the backend.

The body is optional, and `sizeProfile` in it is **ignored**: the size profile is derived on the server side from the `Origin` header (whitelist `app.session-create.profiles`, default `S`). The value in the body is never read (a user could edit it and raise their own quota). The field is kept for backward compatibility. Session isolation is guaranteed by the returned UUID token: each click on the web component's button creates a new, independent session.

The backend requires a valid `Origin` header (set automatically by browsers on every `POST`, impossible to forge in JS): **it governs the size profile**. A non-browser call without `Origin` gets `400`. CORS + the same-origin lock only allow cross-origin creation (the web component calls the API from the host page) from the configured realm (`app.session-create.allowed-origin-suffixes`).

**Response:**

```json
{
  "token": "a1b2c3d4-...",
  "uploadUrl": "https://ge-televerse.app.ge.ch/scan/a1b2c3d4-...",
  "expiresAt": 1708099200000,
  "sizeProfile": "M",
  "maxTotalBytes": 15728640,
  "maxPages": 20
}
```

The `uploadUrl` (`https://<Host>/scan/<token>`) points to the host that serves the SPA and the mobile page, for the mobile handover. It is built from the `Host` header and **not** from the `Origin`: since the web component creates the session from the host page, the `Origin` is that of the form (cross-origin), not that of the SPA.

**One session at a time per workstation.** If `app.originator.enabled` is on (default), the origin IP read from `X-Forwarded-For` is bound to the session (see [`televerse-originators`](#multi-pod-distribution)). A second creation from the same IP is refused as long as the first one is alive. The front end then offers a "j'ai fermé l'autre fenêtre" button that retries the call with `?force=true`: the blocking session is purged on the server side before the new one is created.

| HTTP code | `errorCode`                     | Cause                                                          |
|-----------|---------------------------------|----------------------------------------------------------------|
| `400`     | —                               | `Origin` or `Host` header missing (non-browser call)           |
| `400`     | `MISSING_ORIGINATOR`            | `X-Forwarded-For` header missing while the lock is on          |
| `400`     | `INVALID_ORIGINATOR`            | `X-Forwarded-For` cannot be parsed as an IP address            |
| `409`     | `ORIGINATOR_HAS_ACTIVE_SESSION` | A session is already active for this IP (`expiresAt` returned) |
| `429`     | `SESSION_RATE_LIMITED`          | Per-IP rate limit exceeded (`Retry-After` returned)            |

The `409` response exposes the `expiresAt` of the blocking session to allow a countdown, **but never its token**: behind a shared NAT, a neighboring IP could otherwise guess the token of a session opened by another workstation.

### Subscribe to events (SSE)

```
GET /api/sessions/{token}/events
Accept: text/event-stream
```

Events emitted:

| Event | Description |
|---|---|
| `connected` | Connection established, waiting for an upload |
| `upload-complete` | A document was uploaded and converted to PDF |
| `page-edited` | A page was edited (rotation, deskew, crop, white balance, undo, reset) |
| `page-deleted` | A page was deleted |
| `pages-reordered` | The pages were reordered |
| `phone-connected` | The phone connected (QR scanned) |
| `phone-disconnected` | The phone is done ("Terminé" button) |
| `session-complete` | Session finalized, merged PDF ready |

Example `upload-complete` payload:

```json
{
  "type": "upload-complete",
  "documentId": "a1b2c3d4-....pdf",
  "fileName": "scan.jpg",
  "contentType": "image/jpeg",
  "fileSize": 245000,
  "uploadedAt": "2025-02-16T14:30:00Z",
  "pageId": "page-003",
  "pageIndex": 2,
  "totalPages": 3,
  "totalBytes": 245000,
  "maxTotalBytes": 26214400
}
```

Mutation events (`upload-complete`, `page-deleted`, `pages-reordered`) always carry `totalBytes` and `maxTotalBytes` so the desktop SPA can update its progress bar. `phone-connected`, `phone-disconnected` and `session-complete` only use `documentId` (`totalBytes` at 0).

### Upload a document

```
POST /api/upload/{token}
Content-Type: multipart/form-data

file: (binaire)
```

**Response:**

```json
{
  "documentId": "a1b2c3d4-....pdf",
  "message": "Upload successful",
  "expiresAt": 1708099500000,
  "pageId": "page-003",
  "pageIndex": 2,
  "totalPages": 3,
  "thumbnailUrl": "/api/sessions/a1b2c3d4-.../pages/page-003/thumbnail?v=1708099500000",
  "sizeProfile": "S",
  "totalBytes": 245000,
  "maxTotalBytes": 26214400,
  "pagesAdded": 3,
  "errorCode": null
}
```

Accepted formats: JPEG, PNG, PDF. Ceiling: 50 MB per file (`app.limits.multipart-ceiling`). A multi-page PDF is split automatically: each page becomes an independent entry with its own thumbnail, which can be edited and reordered individually.

The file is **scanned by the antivirus before any processing** (see [Antivirus](#antivirus)): neither an infected file nor an unscanned file in `fail-mode: closed` reaches S3.

On rejection, `errorCode` tells the cause:

| HTTP code | `errorCode`            | Cause                                                              |
|-----------|------------------------|--------------------------------------------------------------------|
| `400`     | `INVALID_MULTIPART`    | More than one file in the request, or malformed multipart body     |
| `413`     | `FILE_TOO_LARGE`       | File over 50 MB, refused by the codec before any processing        |
| `413`     | `SESSION_SIZE_EXCEEDED`| The cumulative quota of the session would be exceeded (S3 rollback done) |
| `409`     | `SESSION_FINALIZING`   | Session being finalized (or `SESSION_FINALIZED`: finalized); no more pages accepted |
| `422`     | `INFECTED_FILE`        | The antivirus detected a signature; the file is discarded          |
| `422`     | `CORRUPT_FILE`         | Unreadable or damaged file (cannot be decoded)                     |
| `429`     | `PAGE_LIMIT_REACHED`   | `maxPages` reached                                                 |
| `429`     | `PDF_TOO_MANY_PAGES`   | Multi-page PDF larger than the remaining slots                     |
| `429`     | `UPLOAD_BUSY`          | Upload admission bulkhead saturated (`Retry-After`)                |
| `503`     | `ANTIVIRUS_UNAVAILABLE`| Antivirus unreachable or not scanning, and `fail-mode: closed` (`Retry-After`) |
| `503`     | `STORAGE_UNAVAILABLE`  | Transient S3 failure (saturated pool, 5xx, TLS reset)              |

### Post-upload image processing

Four processing operations can be triggered on demand on a page that is already uploaded (UI button). Each writes a **new version** of the page (PDF on S3, thumbnail in the cache) under new keys, which the session then adopts under lock: nothing that exists is rewritten, and a refused edit has no effect. A refused edit is one where the page was deleted or changed in the meantime (`409 PAGE_GONE` / `PAGE_CHANGED`), the quota is exceeded (`413 SESSION_SIZE_EXCEEDED`), or the session is being finalized (`409 SESSION_FINALIZING`). See [Session conflicts](docs/api.en.md#session-conflicts).

White balance, perspective correction and cropping rebuild the page from its image: they only apply to pages that come down to a single image (photos, scanned pages). On a PDF page that carries text, vector paths or several images, they answer `422 PAGE_NOT_EDITABLE` without changing anything; rotation (`/Rotate` metadata, lossless) stays possible everywhere.

```
POST /api/sessions/{token}/pages/{pageId}/white-balance   # balance des blancs
POST /api/sessions/{token}/pages/{pageId}/deskew           # correction de perspective
POST /api/sessions/{token}/pages/{pageId}/crop             # recadrage automatique
POST /api/sessions/{token}/pages/{pageId}/rotate?direction=cw|ccw  # rotation 90°
```

Each edit is rejected with `429 EDIT_BUSY` (with `Retry-After`) if its dedicated admission bulkhead is saturated: an edit costs one S3 read and one S3 write, a PDFBox rendering and a thumbnail, so as much as an upload on the connection pool.

#### Undo an edit

```
POST /api/sessions/{token}/pages/{pageId}/undo             # annuler la dernière édition
POST /api/sessions/{token}/pages/{pageId}/reset            # revenir à l'état d'upload initial
```

Two levels of undo, backed by two kept versions of the page:

- **`undo`** goes back to the *previous* version, the one that the last edit replaced. Only one step back.
- **`reset`** ("Annuler tout") goes back to the *initial* version (usually the uploaded one) and forgets both.

No copy is made: the page points again to the keys of the target version, and the abandoned versions are purged once the session has adopted the change.

Both are **idempotent**: with no backup available (page never edited, or already reset) they answer `200` without changing anything. The response carries `undoAvailable`, which tells the front end whether to keep the button active. An unknown page gives `404`, an expired session `400`.

### Page management

```
DELETE /api/sessions/{token}/pages/{pageId}                # supprimer une page
PUT    /api/sessions/{token}/pages/order                   # réordonner les pages
GET    /api/sessions/{token}/pages/{pageId}/thumbnail      # vignette 120px (liste)
GET    /api/sessions/{token}/pages/{pageId}/thumbnail?width=800  # preview (popover édition)
GET    /api/sessions/{token}/preview.pdf                   # aperçu PDF composite (avant finalisation)
```

The `preview.pdf` endpoint merges the current pages in memory and returns the result (`Content-Disposition: inline`). Idempotent, with no S3 upload or deletion; it can be called again while new pages arrive. Multi-page previews (`preview.pdf` and on-the-fly thumbnail rendering) have their own bulkhead: saturation → `429 MERGE_BUSY`.

All mutations (delete, reorder, rotate, deskew, crop, white-balance, undo, reset) return the renewed `expiresAt` so the client can sync its view of the TTL without a separate call to `keep-alive`.

### Multi-device session

```
POST /api/sessions/{token}/keep-alive                      # prolonge la session (bouton "Rester connecté")
POST /api/sessions/{token}/phone-connect                   # téléphone connecté → SSE phone-connected
POST /api/sessions/{token}/phone-disconnect                # téléphone terminé  → SSE phone-disconnected
```

The desktop SPA grays out its interface when it receives `phone-connected` and enables it again on `phone-disconnected`. The `phoneConnected` state is persisted in the session and visible via `GET /sessions/{token}` for SSE reconnection.

### Get a session

```
GET /api/sessions/{token}
```

Returns the session details (including `phoneConnected`) or 404 if expired/nonexistent.

### Finalize a session

```
POST /api/sessions/{token}/finalize
```

Merges all the individual pages into a single composite PDF on S3, then emits the SSE event `session-complete` carrying the `documentId`: the one that the SPA relays to the web component, and that the host application will present to `GET /api/documents/{documentId}`.

**Response:**

```json
{
  "documentId": "a1b2c3d4-....pdf",
  "message": "Session finalized"
}
```

During the merge, the session is frozen (`FINALIZING`): upload, edit, delete and reorder answer `409 SESSION_FINALIZING`. Once the composite PDF is written, the session moves to `FINALIZED` and releases its resources: pages and undo versions are purged from S3 on a best-effort basis (the bucket lifecycle stays the ultimate safety net), and their thumbnails from the Hazelcast cache. A retried finalization returns the same `documentId`; a merge that fails or times out reopens the session.

| HTTP code | `errorCode` | Condition |
|---|---|---|
| `200` | — | Composite PDF written, `session-complete` emitted |
| `400` | — | Session expired/nonexistent, or no page to merge |
| `429` | `FINALIZE_BUSY` | Finalization bulkhead saturated, or another finalization of the session in progress (`Retry-After`) |
| `504` | — | Merge took longer than `app.finalize-timeout` (2 min); session reopened |

Finalization has its **own** bulkhead, separate from the preview one: it holds a permit much longer (up to `app.finalize-timeout`, 2 min), and grouping them would starve the interactive previews.

### Delete a session

```
DELETE /api/sessions/{token}
```

Called by the front end on `beforeunload` via `navigator.sendBeacon`. Releases the originator binding (the IP can open a session again immediately), closes the local SSE sink and purges the orphaned pages on S3 on a best-effort basis.

**Idempotent**: answers `204` even if the session no longer exists, since the browser can emit `beforeunload` several times.

### Retrieving the final PDF (OIDC proxy)

```
GET /api/documents/{documentId}
Authorization: Bearer <JWT>
```

Endpoint dedicated to **host applications** (the State's business forms) to retrieve the composite PDF after finalization. The `documentId` is the one received through the SSE event `session-complete` and relayed by the SPA to the web component (then passed to the host app through the DOM).

**Authentication:** JWT validated via JWKS (env vars `JWK_SET_URI` / `ISSUER_URI`). The `aud` claim must contain `AEL.TELEVERSE`. Every other route stays `permitAll` in Spring Security; the usual same-origin lock applies via CORS.

**200 response:** binary `application/pdf` body (`Content-Disposition: attachment; filename="document.pdf"`).

**Single consumption:** as soon as the response is written successfully, the PDF is deleted from S3. A second call returns `410 Gone`. If the write fails (client disconnection), the deletion does not happen and a retry can succeed.

| HTTP code | Condition |
|---|---|
| `200` | Success, PDF streamed, S3 deletion done |
| `400` | `documentId` does not match the `<uuid>.pdf` format |
| `401` | JWT missing, expired, badly signed or invalid audience |
| `410` | Document already consumed or nonexistent on S3 |

CORS: route open to all origins (the security boundary is the JWT, not the Origin header).

### Full API documentation

See `docs/api.md` and the generated OpenAPI specification in `docs/openapi/`.

The deployed application does **not** serve Swagger UI: springdoc, which provided
it, brought Jackson 2 (through swagger-core) into the production jar. It is now on
the classpath only under the Maven profile `openapi-generation`, which regenerates
`docs/openapi/`:

```bash
mvn -f public/pom.xml verify -Popenapi-generation -Dopenapi-generation=true -Drevision=X.Y.Z
```

Swagger UI locally, on the same basis:

```bash
mvn -f public/pom.xml spring-boot:run -Dopenapi-generation=true -Dspring-boot.run.profiles=dev,openapi
# puis http://localhost:8080/api/swagger-ui.html
```

## PDF conversion and image processing

All uploaded documents are converted into **one PDF per page**, then merged at finalization:

- **Images** (JPEG, PNG): resized to at most 1754px (A4 at 150 DPI), compressed as JPEG at 75% quality, inserted centered on an A4 page with 0.5-inch margins. A JPEG thumbnail (120px) is generated in parallel.
- **Single-page PDF**: recompressed if useful (see Ghostscript below), stored with thumbnail generation.
- **Multi-page PDF**: recompressed **and** split into individual pages in a single Ghostscript pass. Each page is stored separately with its own thumbnail, and can be edited and reordered independently.
- **Finalization**: all the individual pages are merged into a single PDF document on S3.

### Recompression and splitting (Ghostscript)

Ghostscript is invoked as a **subprocess** (binary resolved via the `PATH`, `gswin64c` on the Windows dev profile) for two uses: recompressing an incoming PDF, and splitting a multi-page PDF into standalone pages.

**Why gs rather than PDFBox for splitting.** PDFBox's `Splitter` breaks the encoding of subset fonts (accents come out as garbage characters, `é` → `Ø`) and damages ICC streams. Splitting therefore goes through gs (`recompressAndSplitToPages`), which produces clean standalone pages. The PDFBox path remains as a **fallback**: single-page PDF, or gs unavailable (typically in local dev with no binary installed). A rendering validated under gs proves nothing, since gs is tolerant; check with a strict reader.

**Safeguards.** Recompression is set up so that it never makes an upload fail:

| Safeguard | Effect |
|---|---|
| `--version` probe at startup | Binary missing → the service returns the original PDF, without blocking |
| `size-threshold` (200 KB) | Below it, the gain does not pay for the process overhead: PDF left intact |
| Bounded scheduler (`workers`, `queue-size`) | At most N concurrent `gs` processes; beyond the queue, fallback to the original |
| `timeout` (PT15S) | `gs` is killed, the original is kept |
| Size comparison | Output larger than the input (PDF already optimized, vector) → the original is kept |

**Calibrating the workers.** `app.ghostscript.workers` follows the rule `vCPU - 1` (12 in preprod). The sizing is checked with `televerse.gs.peak.rss.bytes` (max peak RSS of one process since pod startup, via `/proc/<pid>/status:VmHWM`) against the pod's memory limit, and with `televerse.gs.current.rss.bytes` for instantaneous pressure. `televerse.gs.queue.depth` signals a saturating queue, and so abandoned recompressions.

> **Preset and transparency.** `pdf-settings: /ebook` provides the defaults, but the `screen` / `ebook` / `printer` presets **flatten transparency and remove transparency groups**. The service therefore forces `-dColorConversionStrategy=/LeaveColorUnchanged`, and overrides the resolution to `image-resolution-dpi: 300` (the preset caps it at 150 DPI, too aggressive) to stay consistent with `app.image.dpi` of the image→PDF path. Any change to these settings must be validated **on the rendering**, not on the size of the output file.

### Post-upload processing (on demand)

- **Rotation**: 90° clockwise or counterclockwise (Java 2D).
- **White balance**: neutralizes color casts (tungsten or fluorescent lighting) via OpenCV `SimpleWB` (`xphoto` module).
- **Perspective correction**: detects the 4 corners of the document and straightens it (`warpPerspective`). 4-stage cascade:
  1. **DNN (DocAligner)**: ONNX model (lcnet100, ~4.7 MB embedded) that regresses the corners via a heatmap. Robust to perspective, folds and shadows; fails cleanly (null heatmap) on out-of-distribution images.
  2. **Strict**: Canny + approxPolyDP epsilon=0.02 on exactly 4 vertices.
  3. **Lenient**: multi-kernel `MORPH_CLOSE` + multiple epsilons + convex hull, with a minimum score applied.
  4. **minAreaRect**: minimum-area rectangle around the largest contour.

  The DNN is tried first; the classic stages serve as fallback. If all of them fail, the image stays unchanged.
- **Automatic cropping**: detects the document (same cascade) and crops to its bounding rectangle, without correcting the perspective (keeps the original pixels). Complementary to deskew.

The processing runs on a `boundedElastic` scheduler so as not to block the Netty event loop. The OpenCV natives are embedded in the JAR via bytedeco/javacpp-presets (`linux-x86_64` for production, `windows-x86_64` via a Maven profile for local development).

## Configuration

The main properties are in `application.yml` under the `app` prefix:

| Property | Description | Default |
|---|---|---|
| `app.session-ttl` | Session lifetime (ISO-8601), pushed back on each activity | `PT5M` |
| `app.cleanup-interval` | Cleanup interval for expired sessions (ISO-8601) | `PT1M` |
| `app.sse-heartbeat-interval` | SSE heartbeat interval (ISO-8601) | `PT15S` |
| `app.finalize-timeout` | Timeout for the PDF merge | `PT2M` |
| `app.thumbnail-width` | Thumbnail width in pixels | `120` |
| `app.limits.max-pages` | Max number of pages per session | `20` |
| `app.limits.multipart-ceiling` | Max size of a multipart upload | `50MB` |
| `app.limits.profiles.{S,M,L,XL}.max-total-size` | Max size per profile | varies |
| `app.session-create.allowed-origin-suffixes` | Realm of the hosts allowed to create a session cross-origin (creation only). Env var `APP_SESSION_CREATE_ALLOWED_ORIGIN_SUFFIXES` (CSV). | `.ge.ch`, `.etat-ge.ch` |
| `app.session-create.profiles` | Whitelist `suffixe d'hôte → profil de taille`, see [Size profiles by origin](#size-profiles-by-origin) | empty (everything in `S`) |
| `app.cors.allowed-origins` | Origins allowed for the web components. The versioned file declares only the production origin; non-production environments add their own via the env var `APP_CORS_ALLOWED_ORIGINS` (CSV), which **replaces** the list. | production origin |
| `app.originator.enabled` | "One session per origin IP" lock (IMap `televerse-originators`). `false` in dev and for load tests that simulate several workstations from a single IP. | `true` |
| `app.thumbnail-cache.enabled` | Thumbnail cache on the IMap `televerse-thumbnails`. Operations circuit breaker: at `false`, all thumbnail traffic goes back to on-the-fly regeneration, with no redeployment. | `true` |
| `app.thumbnail-cache.ttl` | TTL of a thumbnail entry. Must stay well above `app.session-ttl`, which activity keeps pushing back: a thumbnail set at the first upload must survive a session extended by edits. | `PT30M` |
| `app.antivirus.enabled` | Probe, re-probe and scan of each upload. `false` in dev (no-op). | `true` |
| `app.antivirus.engine` | Engine: `clamd` or `icap` (env `ANTIVIRUS_ENGINE`). An unknown value stops the startup. | `clamd` |
| `app.antivirus.fail-mode` | `closed` → 503 if the engine is down; `open` → error logged and upload accepted. A confirmed infection stays blocked in both cases. | `closed` |
| `app.antivirus.timeout` | Probe timeout (clamd PING; ICAP connection, `OPTIONS` and canary) and ICAP connection timeout | `PT5S` |
| `app.antivirus.scan-timeout` | Timeout of a scan, for both engines. Too short → 503 on legitimate uploads. | `PT30S` |
| `app.antivirus.host` / `.port` | clamd service (env `ANTIVIRUS_HOST` / `ANTIVIRUS_PORT`). `clamd` engine only. | `clamav-svc` / `3310` |
| `app.antivirus.max-stream-size` | Max size of the stream sent to clamd. **≥ `app.limits.multipart-ceiling`**, and to be aligned with `StreamMaxLength` in `clamd.conf`. `clamd` engine only. | `60MB` |
| `app.antivirus.icap.host` / `.port` | ICAP server (env `ANTIVIRUS_ICAP_HOST` / `ANTIVIRUS_ICAP_PORT`). Host required with `engine=icap`; an IPv6 address is written in brackets (`[::1]`). | — / `1344` |
| `app.antivirus.icap.service` | ICAP service path (env `ANTIVIRUS_ICAP_SERVICE`). On c-icap, alias of `virus_scan?allow204=on&sizelimit=off&mode=simple`. | `avscan` |
| `app.antivirus.icap.tls` / `.ssl-bundle` | ICAP over TLS (env `ANTIVIRUS_ICAP_TLS`), trust anchors of the named SSL bundle | `false` / `trustStore` |
| `app.antivirus.icap.profile` | Vendor profile that reads the infection headers | `c-icap-clamav` |
| `app.antivirus.probe-interval` | Period of the re-probe (feeds `televerse.av.available`) | `PT30S` |
| `app.ghostscript.binary-name` | Binary resolved via the `PATH` (`gswin64c` on the dev profile) | `gs` |
| `app.ghostscript.workers` | Max concurrent `gs` processes. Rule: `vCPU - 1`. | `12` |
| `app.ghostscript.queue-size` | Queue depth of the bounded scheduler; beyond it, fallback to the original PDF | `50` |
| `app.ghostscript.size-threshold` | Below it, no recompression (marginal gain vs. overhead) | `200KB` |
| `app.ghostscript.timeout` | Timeout per `gs` call; exceeded → `gs` killed, original kept | `PT15S` |
| `app.ghostscript.pdf-settings` | Base preset. The service also forces `-dColorConversionStrategy=/LeaveColorUnchanged`. | `/ebook` |
| `app.ghostscript.image-resolution-dpi` | Downsampling resolution, aligned with `app.image.dpi` (the preset would cap it at 150) | `300` |
| `app.admission.{upload,edit,merge,finalize}.max-concurrent` | Per-pod bulkheads → `429 *_BUSY` beyond them | `8` / `8` / `100` / `100` |
| `app.security.enabled` | Enables the Spring Security chain (JWT on `/api/documents/**`). `false` in dev for local development. | `true` |
| `app.security.jwt-audience` | Expected value in the `aud` claim of the retrieval proxy's JWT | `AEL.TELEVERSE` |
| `spring.security.oauth2.resourceserver.jwt.jwk-set-uri` | JWKS URL of the identity provider (env `JWK_SET_URI`) | — |
| `spring.security.oauth2.resourceserver.jwt.issuer-uri` | Expected issuer in the `iss` claim (env `ISSUER_URI`) | — |

### Size profiles by origin

Each session gets a size profile, a "T-shirt size", that caps the cumulative
volume of its pages (`app.limits.profiles`):

| Profile | Max volume per session |
|---|---|
| `S` | 5 MB |
| `M` | 15 MB |
| `L` | 50 MB |
| `XL` | 200 MB |

The number of pages is capped separately, by `app.limits.max-pages`, whatever the
profile.

The profile is **never chosen by the client**: it is derived from the `Origin` header of
`POST /api/sessions`, that is, from the host of the form that embeds the web
component (see [Create a session](#create-a-session)). The mapping is declared
in `app.session-create.profiles`:

```yaml
app:
  session-create:
    profiles:
      - { suffix: formulaire.demarches.etat-ge.ch, profile: XL }
      - { suffix: .demarches.etat-ge.ch,           profile: L }
      - { suffix: .ge.ch,                          profile: M }
```

Resolution rules:

- **The `Origin` as the backend receives it.** The comparison uses the `Origin`
  header that reaches the backend, after the reverse proxies and the router, not
  the address that the user sees in their browser. If a proxy rewrites the header,
  the rewritten value is the one to declare. The authoritative source is the log
  line described below, which records the exact value received.
- **A host suffix, not a URL.** The scheme and port of the `Origin` are removed
  before the comparison: an entry `https://formulaire.demarches.etat-ge.ch` will
  never match anything. Write the host alone.
- **Label boundary.** The leading dot is optional: `ge.ch` and `.ge.ch`
  match `x.ge.ch` and the apex `ge.ch`, never `evil-ge.ch`. A full host therefore
  targets that host and its subdomains.
- **The most specific wins.** When several suffixes match, the longest one
  wins, whatever the order of the list. In the example,
  `formulaire.demarches.etat-ge.ch` gets `XL`, `autre.demarches.etat-ge.ch` gets
  `L`.
- **Not in the list → `S`.** An origin missing from the list gets `S`: never
  an implicit escalation.
- **The host must also be allowed to create.** An entry only has an effect if the host
  belongs to the realm `app.session-create.allowed-origin-suffixes` (or appears in
  `app.cors.allowed-origins`). Otherwise CORS refuses the creation before the profile
  is even resolved.

The versioned file leaves the list empty: form hosts differ from one
environment to the next, and the list is set at deployment through **indexed**
environment variables, one `SUFFIX` / `PROFILE` pair per entry:

```bash
APP_SESSIONCREATE_PROFILES_0_SUFFIX=formulaire.demarches.etat-ge.ch
APP_SESSIONCREATE_PROFILES_0_PROFILE=XL
APP_SESSIONCREATE_PROFILES_1_SUFFIX=.demarches.etat-ge.ch
APP_SESSIONCREATE_PROFILES_1_PROFILE=L
```

The indexes start at `0` and follow each other with no gap: a skipped index leaves the
following entries unbound, and the application refuses to start
(`UnboundConfigurationPropertiesException`). As with `APP_CORS_ALLOWED_ORIGINS`,
these variables **replace** the YAML list instead of adding to it.

To find the forms to add, the backend logs at `INFO` each
creation from an origin not in the list, with the `Origin` as it received it
("Création de session depuis une origine hors whitelist de profils : https://…").
The host in this line is the one to add to the list. The histogram
`televerse.session.final.bytes`, tagged `sizeProfile`, shows whether the real volumes of a
profile are getting close to its ceiling.

S3 configuration under `spring.cloud.aws`:

| Property | Description |
|---|---|
| `spring.cloud.aws.s3.endpoint` | URL of the S3 endpoint |
| `spring.cloud.aws.s3.bucket` | Bucket name |
| `spring.cloud.aws.credentials.access-key` | Access key (via env variable `S3_ACCESS_KEY`) |
| `spring.cloud.aws.credentials.secret-key` | Secret key (via env variable `S3_SECRET_KEY`) |

## Development

### Prerequisites

- Java 21+
- Maven 3.9+

### Run locally

```bash
mvn spring-boot:run -Dspring-boot.run.profiles=dev
```

The `dev` profile lets the app run without any external service:
- **Embedded Hazelcast** (no cluster required)
- **S3 simulated on disk** via `FakeS3AsyncClient` (`~/.ge-televerse/s3-dev/`)
- **Permissive CORS** (all origins)
- **Antivirus disabled** (`app.antivirus.enabled: false`): no antivirus engine to run locally; `scan(...)` is a no-op
- **Originator lock disabled**: a single workstation = a single IP, so the second session creation in the same TTL window would trigger a `409` whenever the `beforeunload` did not have time to go out
- **Dummy truststore** for the SSL bundles not used locally
- **DEBUG logs** on the application code

Ghostscript is **not** required locally: with no binary on the `PATH`, recompression is simply skipped and multi-page splitting goes through PDFBox. To exercise the real path, install Ghostscript (the dev profile looks for `gswin64c` on Windows). Be careful then: the PDFBox fallback damages subset fonts, so a splitting test done without `gs` does not reflect production.

The Spring Devtools `RestartClassLoader` is disabled via the Maven plugin's `jvmArguments` to avoid a Hazelcast `ClassCastException` at startup. A launch from IntelliJ keeps hot reload.

### Run the tests

```bash
mvn test
```

The tests are pure unit tests (Mockito, no Spring context) except `PdfServiceTest` (PDFBox conversions), `WhiteBalanceServiceTest` and `PerspectiveCorrectionServiceTest` (real OpenCV, skipped if the natives are missing), and `DocumentControllerTest`, which boots a `@SpringBootTest` (dev profile, embedded Hazelcast, FakeS3) to exercise the Spring Security chain + audience validator end to end, with an RSA key generated on the fly to sign test JWTs without WireMock or an HTTP JWKS.

**ICAP engine tests against a real stack.** `src/test/docker/icap/` describes a c-icap + ClamAV stack (and a c-icap deliberately without engine, profile `no-engine`). The tests that use it (`IcapScannerLiveTest`, `IcapNoEngineLiveTest`, `AntivirusUploadIcapTest` through the upload endpoint) are skipped without it, as the Surefire report shows; with `-Dicap.it.required=true`, they fail instead of being skipped. The c-icap without engine is started without `--wait`: its probe, which scans the EICAR canary, reports it unhealthy, as intended (see `src/test/docker/icap/README.md`):

```bash
docker compose -f src/test/docker/icap/compose.yaml up -d --build --wait
docker compose -f src/test/docker/icap/compose.yaml --profile no-engine up -d c-icap-no-engine
ICAP_TEST_ENDPOINT=127.0.0.1:1344 ICAP_TEST_NO_ENGINE_ENDPOINT=127.0.0.1:1345 mvn test -Dicap.it.required=true
docker compose -f src/test/docker/icap/compose.yaml --profile no-engine down -v
```

Without the stack, the unit tests of the ICAP client go through an in-process fake server that replays exchanges recorded on c-icap (`src/test/resources/fixtures/icap/`).

### Generate the OpenAPI specification

```bash
mvn verify -Popenapi-generation -Dopenapi-generation=true -DskipTests
```

The output file is `docs/openapi/openapi-ge-televerse.yaml`.

### Run in a container

```bash
mvn -DskipTests package
docker build -t ge-televerse-back:dev .
docker run --rm -p 8080:8080 -p 9000:9000 -e SPRING_PROFILES_ACTIVE=dev ge-televerse-back:dev
```

The [`Dockerfile`](Dockerfile) of this repository starts from a public OpenJDK 21 image and
installs Ghostscript. It is a **development** image: it lets you exercise the
real Ghostscript path without installing it on your workstation. The image deployed in
production is built elsewhere, from a hardened base; see
[Deployment](#deployment).

## Project structure

```
src/main/java/ch/ge/ael/geteleverse/
├── GeTeleverseApplication.java
├── config/
│   ├── …AdmissionProperties.java       # Bulkheads upload / edit / merge / finalize
│   ├── AntivirusConfiguration.java     # Choix du scanner selon app.antivirus.engine
│   ├── AntivirusProperties.java        # Moteur, timeouts, fail-mode ; hôte et port clamd
│   ├── AppSecurityProperties.java       # Toggle + audience JWT (record)
│   ├── AwsProperties.java              # Configuration S3 (record)
│   ├── CorsConfig.java                 # CORS WebFlux (ouvert sur /documents/**, restreint ailleurs)
│   ├── FakeS3AsyncClient.java          # S3 simulé sur disque (profil dev)
│   ├── GhostscriptProperties.java      # Binaire, workers, seuils, preset de recompression
│   ├── IcapProperties.java             # Moteur icap : hôte, port, service, TLS, profil
│   ├── HazelcastConfiguration.java     # Client (prod) / Embedded (dev), service-dns depuis HAZELCAST_NAMESPACE
│   ├── LimitsProperties.java           # Profils de taille (S/M/L/XL)
│   ├── OpenApiConfiguration.java       # Métadonnées Springdoc
│   ├── OriginatorProperties.java       # Toggle du verrou « une session par IP »
│   ├── ResourceServerConfiguration.java # ReactiveJwtDecoder + validateur d'audience
│   ├── SameOriginWebFilter.java        # Verrou same-origin (realm autorisé)
│   ├── SessionCreateProperties.java    # Whitelist Origin → profil de taille
│   ├── SessionRateLimitProperties.java # Bucket de création par IP
│   ├── ThumbnailCacheProperties.java   # Toggle + TTL du cache de vignettes
│   ├── S3Configuration.java            # S3AsyncClient avec TLS custom (profil !dev), bypass proxy egress
│   ├── S3DevConfiguration.java         # Câblage du fake S3 (profil dev)
│   ├── S3MetricsPublisher.java         # Expose les compteurs du pool Netty SDK en jauges Micrometer
│   └── SecurityConfiguration.java      # Chaîne Spring Security WebFlux (JWT sur /documents/**)
├── controller/
│   ├── DocumentController.java         # Proxy OIDC GET /documents/{id} (one-shot, 410 Gone)
│   ├── GlobalExceptionHandler.java     # Gestion centralisée des erreurs
│   ├── SessionController.java          # Sessions, SSE, pages, finalize, preview, édition
│   └── UploadController.java           # Upload depuis mobile (image / PDF mono / PDF multi)
├── model/
│   ├── OriginatorBinding.java           # Lien IP d'origine → session active (record)
│   ├── PageInfo.java                    # Métadonnées d'une page (record)
│   ├── SizeProfile.java                 # Enum S/M/L/XL
│   ├── UploadEvent.java                 # Événement SSE (record)
│   └── UploadSession.java              # Session avec pages, sizeProfile, TTL (record)
└── service/
    ├── AntivirusService.java            # Politique du scan : fail-mode, timeout, métriques, probe
    ├── ClamdScanner.java                # Moteur clamd : INSTREAM, PING borné, client recréé sur échec
    ├── MalwareScanner.java              # Interface d'un moteur de scan (+ ScanVerdict, ProbeResult)
    ├── icap/                            # Moteur icap : client RFC 3507, profil c-icap, sonde canari
    ├── DocAlignerDocumentDetector.java  # Détection des 4 coins via CNN (ONNX Runtime + DocAligner)
    ├── GhostscriptService.java          # Recompression et découpe PDF via gs
    ├── IpSessionRateLimiter.java        # Bucket de création de session par IP
    ├── OriginatorResolver.java          # Extraction/validation de l'IP depuis X-Forwarded-For
    ├── PdfService.java                  # Conversion image→PDF, fusion, vignettes, rotation, transformation d'image embarquée
    ├── PerspectiveCorrectionService.java # Deskew + crop, cascade DNN + 3 étages OpenCV
    ├── SessionService.java              # IMap sessions + originators, ITopic uploads, sinks SSE
    ├── StorageService.java              # Stockage S3 + orchestration traitements (deskew, crop, rotate, white-balance, preview, finalize)
    ├── ThumbnailCacheService.java       # Cache des vignettes sur l'IMap televerse-thumbnails
    ├── TmpFileHealthIndicator.java      # Sonde d'occupation du répertoire temporaire
    ├── TmpFileMonitor.java              # Surveillance des fichiers temporaires Ghostscript
    └── WhiteBalanceService.java         # Balance des blancs via OpenCV SimpleWB
```

## Deployment

> **Where the build chain lives.** This repository holds the source code, its documentation and
> its Maven build. The integration pipeline, the production Dockerfile and the
> Sonar analysis properties live in a separate internal repository, which references
> this one as a submodule. This separation keeps out of the public repository everything that
> names the State's infrastructure (registries, machines, publishing keys),
> in line with point 3 of the [open source charter](charte_open_source.en.md). What
> follows therefore describes the deployment target, not a procedure that can be run from this
> repository.

The backend is packaged as a JAR with a Java 21 image. **The image must embed the Ghostscript binary** (`gs`, resolved via the `PATH`): without it the application starts and works, but recompression is disabled and splitting of multi-page PDFs falls back to PDFBox, which damages subset fonts.

External dependencies:

- **Hazelcast cluster**: dedicated namespace, reached through DNS discovery (see `HAZELCAST_NAMESPACE`). The configuration of the `televerse-thumbnails` map must be set on the members.
- **`clamav-svc`**: shared ClamAV service (2 replicas), port 3310 (`clamd` engine). With the `icap` engine, an ICAP server instead, which follows the contract of the [Antivirus](#antivirus) section. In `fail-mode: closed`, the unavailability of the antivirus makes uploads fail with `503`: this is deliberate, but it makes it an availability dependency to monitor (`televerse.av.available`).
- **S3**: on-prem endpoint.

Required environment variables:

- `S3_ACCESS_KEY` / `S3_SECRET_KEY`: S3 credentials
- `JWK_SET_URI`: JWKS URL of the identity provider (consumed by `spring.security.oauth2.resourceserver.jwt.jwk-set-uri`)
- `ISSUER_URI`: expected issuer in the `iss` claim (same conventions as `api-config` / `api-usager`)
- `HAZELCAST_NAMESPACE`: namespace of the Hazelcast cluster
- `ANTIVIRUS_ENGINE`: antivirus engine, `clamd` (default) or `icap`
- `ANTIVIRUS_HOST` / `ANTIVIRUS_PORT`: clamd service, if different from `clamav-svc:3310`
- `ANTIVIRUS_ICAP_HOST` / `ANTIVIRUS_ICAP_PORT` / `ANTIVIRUS_ICAP_SERVICE`: ICAP server, with `ANTIVIRUS_ENGINE=icap`
- `ANTIVIRUS_ICAP_TLS`: `true` to speak ICAP over TLS (default `false`)
- `APP_CORS_ALLOWED_ORIGINS`: CORS origins (CSV). **Required outside production**: the
  versioned file declares only the production origin, and this variable
  replaces the list instead of adding to it (put the production origin back in it if
  the environment serves it too)
- `javax.net.ssl.trustStore` / `javax.net.ssl.trustStorePassword`: truststore for internal TLS (SSL bundle)

Health checks are available via Actuator. **The management surface is exposed on a
port separate from business traffic** (`management.server.port: 9000`), so `/actuator/**` can only be reached from inside the cluster (Prometheus scrape + kubelet probes), never from the Internet.

- Liveness: `GET :9000/actuator/health/liveness`
- Readiness: `GET :9000/actuator/health/readiness`
- Prometheus metrics: `GET :9000/actuator/prometheus`

Specific operational metrics exposed on `/actuator/prometheus` (in addition to the business `televerse.*` metrics):

- `aws_sdk_http_max_concurrency` / `available` / `leased` / `pending_acquires`: state of the connection pool of the Netty S3 client. Diagnoses pool exhaustion or connection leaks (see the egress proxy incident after the Spring Boot 4 migration).
- `resilience4j_bulkhead_available_concurrent_calls`: free slots in the upload admission bulkhead (exposed automatically).
- `televerse_av_available`: availability of the antivirus engine (0/1), refreshed by the re-probe; with ICAP, also 0 when the EICAR canary comes back clean. **Alert if 0 for > 1 min**: in `fail-mode: closed`, every upload fails during that time.
- `televerse_av_scan_duration` (tags `result=clean|infected|error`), `televerse_av_scan_bytes`, `televerse_av_infections_total`: scan activity.
- `televerse_gs_duration` (tags `status=success|failure|timeout|skipped`), `televerse_gs_input_bytes` / `output_bytes`: Ghostscript activity.
- `televerse_gs_concurrent` / `televerse_gs_queue_depth`: occupancy of the bounded scheduler; a queue that stays high signals abandoned recompressions.
- `televerse_gs_peak_rss_bytes` / `televerse_gs_current_rss_bytes`: memory of the `gs` processes (Linux only, 0 in Windows dev). This is the series to compare with the pod's memory limit to calibrate `app.ghostscript.workers`.
- `televerse_thumbnail_cache` (tags `result=hit|miss|error`): efficiency of the thumbnail cache.
- `televerse_originator_rejections` (tag `errorCode`): tells legitimate refusals apart from XFF failures / network misconfiguration.
- `televerse_preview_errors` (tags `op`, `cause=missing|transient`): a spike of `transient` points to S3 saturation, to tell apart from legitimate 404s.

> **S3 note:** the Netty S3 client forces `useSystemPropertyValues(false)` and `useEnvironmentVariableValues(false)` on its `ProxyConfiguration`: the endpoint is on-prem, and the egress proxy configured by the platform would otherwise cause `Acquire operation took longer than 10000 milliseconds` timeouts on every upload. See `S3Configuration.java`.

## Contact & Support

* **General questions:** Write to us at [opensource@etat.ge.ch](mailto:opensource@etat.ge.ch).
* **Security vulnerabilities:** Do not open a public issue. Please refer to the security instructions in the [SECURITY.en.md](SECURITY.en.md) file.

## Governance and related documents

- [LICENSE](LICENSE): Apache 2.0 license, the State's default license for code.
- [NOTICE](NOTICE): attributions of the redistributed third-party works (DocAligner, ONNX Runtime).
- [CONTRIBUTING.en.md](CONTRIBUTING.en.md): report a bug, propose a change, code and commit conventions.
- [CHANGELOG.en.md](CHANGELOG.en.md): changes by version, in the Keep a Changelog format.
- [SECURITY.en.md](SECURITY.en.md): supported versions, vulnerability reporting, handling of security fixes, secrets management, SAST/SCA/SBOM.
- [charte_open_source.en.md](charte_open_source.en.md): copy of the open source charter of the
  Republic and canton of Geneva, to which the team commits for the publication of this code.
- [docs/api.en.md](docs/api.en.md) and `docs/openapi/`: detailed API contract.
