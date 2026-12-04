<!-- source: docs/api.md@b9d4b9f -->
# GE-Televerse Backend API

[Français](api.md) | **English**

Documentation of the GE-Televerse backend REST API. All endpoints are under the `/api` prefix (configured through `spring.webflux.base-path`).

## OpenAPI specification

The OpenAPI 3.1 spec is generated automatically by springdoc and the Maven plugin `springdoc-openapi-maven-plugin`. To regenerate it:

```bash
mvn verify -Popenapi-generation -Dopenapi-generation=true -DskipTests
```

The generated file is `docs/openapi/openapi-ge-televerse.yaml`. It is versioned in the repository so that API changes are visible in merge requests.

## Overview

The backend lets users scan documents from their phone and assemble them into a single PDF stored on S3. The typical flow:

1. The desktop SPA creates a session (`POST /api/sessions`) and shows a QR code
2. The SPA subscribes to SSE events (`GET /api/sessions/{token}/events`)
3. The mobile scans the QR code and reports its connection (`POST /api/sessions/{token}/phone-connect`) — the desktop grays out its interface
4. The mobile uploads photos (`POST /api/upload/{token}`)
5. The mobile is done (`POST /api/sessions/{token}/phone-disconnect`) — the desktop enables its interface again
6. The desktop finalizes the session (`POST /api/sessions/{token}/finalize`)
7. The `documentId` is passed to the web component via `postMessage`, then to the host application
8. The host application fetches the PDF via `GET /api/documents/{documentId}` with an OIDC JWT (audience `AEL.TELEVERSE`) — single consumption, immediate S3 deletion

Steps 3-5 can repeat (the user can go back and forth between desktop and mobile).

---

## Sessions

### POST /api/sessions

Creates a new scan session.

**Request body:**

| Field | Type | Required | Description |
|-------|------|--------|-------------|
| `sizeProfile` | string | no | **Ignored.** The size profile is derived on the server side from the `Origin` header (whitelist `app.session-create.profiles`, default `S`). The value in the body is never read — a user could edit it (DOM attribute, request replay) and raise their own quota. The field is kept for backward compatibility. |

The whole body is optional. A session is isolated by the UUID token returned — each click in the host creates a new session, and the previous one is implicitly abandoned.

**Headers:**

| Header | Required | Description |
|--------|--------|-------------|
| `Origin` | yes | ACTUAL origin of the caller (the `<ge-televerse>` web component, on the host page). **Trusted source that governs the size profile** (see body). Set automatically by browsers on every `POST`, cannot be forged in JS; a call without `Origin` (curl, server-to-server) returns `400`. CORS + the same-origin lock allow cross-origin creation only from the configured realm (`app.session-create.allowed-origin-suffixes`, e.g. `.ge.ch`). |
| `Host` | yes | Host that serves the SPA/API — used to build `uploadUrl` (scheme `https` + `Host`). |

**Response 200:**

```json
{
  "token": "a1b2c3d4-...",
  "uploadUrl": "https://host/scan/a1b2c3d4-...",
  "expiresAt": 1713693600000,
  "sizeProfile": "S",
  "maxTotalBytes": 26214400,
  "maxPages": 100
}
```

The `uploadUrl` is built as `https://<Host>/scan/<token>` — in production, the host that serves the API also serves the SPA and the mobile. It is NO longer inferred from the `Origin`: since the web component creates the session from the host page, the `Origin` is that of the form (cross-origin), not that of the SPA.

### GET /api/sessions/{token}

Gets the current state of a session.

**Response 200:**

```json
{
  "session": {
    "token": "a1b2c3d4-...",
    "documentId": "a1b2c3d4-....pdf",
    "sizeProfile": "S",
    "createdAt": "2026-04-21T06:00:00Z",
    "expiresAt": "2026-04-21T06:15:00Z",
    "pages": [],
    "pageCounter": 0,
    "phoneConnected": false
  },
  "sizeProfile": "S",
  "totalBytes": 0,
  "maxTotalBytes": 26214400,
  "maxPages": 100
}
```

### GET /api/sessions/{token}/events

Server-Sent Events (SSE) stream to receive notifications in real time.

**Produces:** `text/event-stream`

**Event types:**

| Type | Trigger | Key fields |
|------|-------------|-------------|
| `upload-complete` | Page uploaded | `fileName`, `contentType`, `fileSize`, `pageId`, `pageIndex`, `totalPages`, `totalBytes`, `maxTotalBytes` |
| `page-deleted` | Page deleted | `pageId`, `totalPages`, `totalBytes`, `maxTotalBytes` |
| `pages-reordered` | Pages reordered | `totalPages`, `totalBytes`, `maxTotalBytes` |
| `phone-connected` | Phone connected (QR scanned) | `documentId` |
| `phone-disconnected` | Phone done ("Terminé" button) | `documentId` |
| `session-complete` | Session finalized | `documentId`, `totalPages` |

### POST /api/sessions/{token}/finalize

Merges all pages into a single PDF on S3 and closes the session.

The session first goes to `FINALIZING`: until the merge ends, any content mutation
(upload, edit, deletion, reordering) gets `409` `SESSION_FINALIZING` — the merged page
list is the one at that moment. Once the composite PDF is written, the session goes to
`FINALIZED` and its pages are purged. A merge that fails, times out or is abandoned by
the client (disconnection) reopens the session; the merge of a dead pod releases it
when the lease expires (`app.finalize-timeout` + 30 s).

**Idempotent**: retried on a session that is already finalized (lost response, retry),
it returns `200` and the same `documentId` without merging again.

**Response 200:**

```json
{
  "documentId": "a1b2c3d4-....pdf",
  "message": "Session finalisée"
}
```

**Errors:**
- `400` — Invalid or expired session, or no page to merge
- `429` `FINALIZE_BUSY` — Finalization admission control saturated (bulkhead `finalize`, separate from previews), **or** another finalization of the same session is in progress. Retryable after `Retry-After`: the retry gets the `documentId` once the first one is done.
- `504 Gateway Timeout` — the merge exceeded the configured timeout (`app.finalize-timeout`, default 2 min). The session is reopened. **The client timeout must be longer than this value**, otherwise the client abandons a merge that is still running.

### GET /api/sessions/{token}/preview.pdf

Preview of the composite PDF before finalization. Merges the current pages in memory and returns the result. **Idempotent**: can be called again while new pages arrive. Does not touch S3 and deletes no page.

**Produces:** `application/pdf`

**Headers:**

| Header | Value |
|--------|--------|
| `Content-Type` | `application/pdf` |
| `Content-Disposition` | `inline; filename="preview.pdf"` |
| `Cache-Control` | `no-cache, private` |

**Errors:**
- `404 Not Found` — session expired/nonexistent OR no page in the session
- `429` `MERGE_BUSY` — Assembly admission control saturated (bulkhead `merge`). Retryable after `Retry-After`.

### POST /api/sessions/{token}/keep-alive

Extends the session without any other action. Used by the desktop SPA when the user clicks "Rester connecté" before the timeout expires.

**Response 200:**

```json
{
  "expiresAt": 1713694500000
}
```

**Errors:**
- `400` — Invalid or expired session

### POST /api/sessions/{token}/phone-connect

Reports that the phone has connected to the session (QR code scanned, upload page open). The desktop SPA receives an SSE event `phone-connected` to gray out its interface. Renews the TTL.

**Response 200:**

```json
{
  "message": "Phone connected",
  "expiresAt": 1713694500000
}
```

**Errors:**
- `400` — Invalid or expired session

### POST /api/sessions/{token}/phone-disconnect

Reports that the phone is done ("Terminé" button). The desktop SPA receives an SSE event `phone-disconnected` to enable its interface again. Renews the TTL.

**Response 200:**

```json
{
  "message": "Phone disconnected",
  "expiresAt": 1713694500000
}
```

**Errors:**
- `400` — Invalid or expired session

### POST /api/sessions/{token}/pages/{pageId}/deskew

Applies automatic perspective correction to an existing page. Detects the document in the image and deskews it into a rectangle. If detection fails, the image stays unchanged.

**Response 200:**

```json
{
  "message": "Correction de perspective appliquée",
  "applied": true,
  "totalBytes": 512000,
  "maxTotalBytes": 26214400,
  "expiresAt": 1713694500000
}
```

| Field | Description |
|-------|-------------|
| `applied` | `true` if the document was detected and deskewed, `false` otherwise |
| `totalBytes` | Total size of the session after correction (may have changed) |
| `expiresAt` | New expiration of the session (epoch ms) — the mutation renews the TTL |
| `message` | Text description of the result |

**Detection pipeline (tolerant cascade):**

1. **Strict stage** — Canny + dilate + `approxPolyDP` with 4 vertices. Ideal case (clean document, plain background).
2. **Flexible stage** — `MORPH_CLOSE` with several kernel sizes (0.5% to 5% of min(w,h)) to fill the gaps between articles on magazine photos. Multi-epsilon `approxPolyDP`, falls back to the convex hull if needed.
3. **`minAreaRect` stage** — rectangular quad fallback on the largest substantial contour.

Score = `(quadArea / imageArea) × rectangularity`. The best candidate overall wins, provided it reaches a minimum score (0.15) and a minimum margin from the edges (0.5%).

If all stages fail, the image stays unchanged and the response returns `applied: false`.

**Errors:**
- `400` — Invalid or expired session
- `404` — Page not found in the session
- `409` `PAGE_GONE` · `PAGE_CHANGED` · `SESSION_FINALIZING` · `SESSION_FINALIZED` — see [Session conflicts](#session-conflicts)
- `413` `SESSION_SIZE_EXCEEDED` — the new version of the page would exceed `maxTotalBytes`; the page stays unchanged
- `422` `PAGE_NOT_EDITABLE` — the page is not just an image (PDF page with text, vector paths or several images): rebuilding it from its image would erase the rest. Rotation and deletion are still possible.
- `429` `EDIT_BUSY` — Edit admission control saturated (bulkhead `edit`). Retryable after `Retry-After`. Same semantics as `UPLOAD_BUSY` on the client side.

### POST /api/sessions/{token}/pages/{pageId}/crop

Automatically crops a page to the detected document. Uses the same cascading detection pipeline as deskew, but applies a simple crop (`boundingRect`) instead of a perspective transformation. Keeps the original pixels, without resampling. If detection fails, the image stays unchanged.

**Response 200:**

```json
{
  "message": "Recadrage appliqué",
  "applied": true,
  "totalBytes": 412000,
  "maxTotalBytes": 26214400,
  "expiresAt": 1713694500000
}
```

| Field | Description |
|-------|-------------|
| `applied` | `true` if the document was detected and cropped, `false` otherwise |
| `expiresAt` | New expiration of the session (epoch ms) |

**Errors:**
- `400` — Invalid or expired session
- `404` — Page not found in the session
- `409` `PAGE_GONE` · `PAGE_CHANGED` · `SESSION_FINALIZING` · `SESSION_FINALIZED` — see [Session conflicts](#session-conflicts)
- `413` `SESSION_SIZE_EXCEEDED` — the new version of the page would exceed `maxTotalBytes`; the page stays unchanged
- `422` `PAGE_NOT_EDITABLE` — the page is not just an image (PDF page with text, vector paths or several images): rebuilding it from its image would erase the rest. Rotation and deletion are still possible.
- `429` `EDIT_BUSY` — Edit admission control saturated (bulkhead `edit`). Retryable after `Retry-After`. Same semantics as `UPLOAD_BUSY` on the client side.

### POST /api/sessions/{token}/pages/{pageId}/white-balance

Applies white balance correction (OpenCV SimpleWB) to an existing page. Neutralizes color casts caused by lighting. The page geometry is preserved: only the pixels of the embedded image are changed (no PDF→image→PDF re-render, which would shrink the content a little more each time).

**Response 200:**

```json
{
  "message": "Balance des blancs appliquée",
  "totalBytes": 512000,
  "maxTotalBytes": 26214400,
  "expiresAt": 1713694500000
}
```

**Errors:**
- `400` — Invalid or expired session
- `404` — Page not found in the session
- `409` `PAGE_GONE` · `PAGE_CHANGED` · `SESSION_FINALIZING` · `SESSION_FINALIZED` — see [Session conflicts](#session-conflicts)
- `413` `SESSION_SIZE_EXCEEDED` — the new version of the page would exceed `maxTotalBytes`; the page stays unchanged
- `422` `PAGE_NOT_EDITABLE` — the page is not just an image (PDF page with text, vector paths or several images): rebuilding it from its image would erase the rest. Rotation and deletion are still possible.
- `429` `EDIT_BUSY` — Edit admission control saturated (bulkhead `edit`). Retryable after `Retry-After`. Same semantics as `UPLOAD_BUSY` on the client side.

### POST /api/sessions/{token}/pages/{pageId}/rotate

Applies a 90° rotation to an existing page through the PDF `/Rotate` metadata (lossless, page dimensions unchanged). The thumbnail is regenerated to show the new orientation.

**Parameters:**

| Parameter | In | Type | Required | Description |
|-----------|-----|------|--------|-------------|
| `direction` | query | string | no | `cw` (clockwise, default) or `ccw` (counterclockwise) |

**Response 200:**

```json
{
  "message": "Page tournée",
  "totalBytes": 512000,
  "maxTotalBytes": 26214400,
  "expiresAt": 1713694500000
}
```

**Errors:**
- `400` — Invalid or expired session
- `404` — Page not found in the session
- `409` `PAGE_GONE` · `PAGE_CHANGED` · `SESSION_FINALIZING` · `SESSION_FINALIZED` — see [Session conflicts](#session-conflicts)
- `413` `SESSION_SIZE_EXCEEDED` — the new version of the page would exceed `maxTotalBytes`; the page stays unchanged
- `429` `EDIT_BUSY` — Edit admission control saturated (bulkhead `edit`). Retryable after `Retry-After`. Same semantics as `UPLOAD_BUSY` on the client side.

---

### DELETE /api/sessions/{token}/pages/{pageId}

Deletes a page from the session, then purges its objects (PDF on S3, thumbnail in the
cache) — undo versions included.

**Response 200:**

```json
{
  "message": "Page supprimée",
  "totalPages": 2,
  "totalBytes": 512000,
  "maxTotalBytes": 26214400,
  "expiresAt": 1713694500000
}
```

**Errors:**
- `400` — Invalid or expired session
- `404` — Page not found in the session
- `409` `SESSION_FINALIZING` · `SESSION_FINALIZED` — see [Session conflicts](#session-conflicts)

### PUT /api/sessions/{token}/pages/order

Reorders the pages of the session.

**Request body:**

```json
{
  "pageIds": ["page-003", "page-001", "page-002"]
}
```

The list must contain exactly the same `pageId` values as the current session, each
once. It is checked twice: on receipt (`400` if it does not match the session as read)
and under the session lock (`409` `PAGES_CHANGED` if a page was added or deleted in the
meantime).

**Response 200:**

```json
{
  "message": "Pages réordonnées",
  "totalPages": 3,
  "expiresAt": 1713694500000
}
```

**Errors:**
- `400` — Invalid or expired session, `pageIds` missing, or list that does not match the pages of the session
- `409` `PAGES_CHANGED` · `SESSION_FINALIZING` · `SESSION_FINALIZED` — see [Session conflicts](#session-conflicts)

### Session conflicts

Mutations are checked under the session lock, against the authoritative state: a
conflict writes nothing, and retrying the same request does not resolve it. The client
reloads the session (`GET /api/sessions/{token}`) and then, if needed, lets the user
start again. Body: `{"error": "<code>", "message": "…"}`.

| HTTP code | `error`               | Condition |
|-----------|-----------------------|-----------|
| `409`     | `PAGE_GONE`           | The page was deleted during the edit. |
| `409`     | `PAGE_CHANGED`        | The page was changed (another edit, undo, another device) since it was read; the edit started from a superseded version. |
| `409`     | `PAGES_CHANGED`       | Reordering: the list no longer matches the pages of the session. |
| `409`     | `SESSION_FINALIZING`  | Finalization in progress: the content of the session is frozen. |
| `409`     | `SESSION_FINALIZED`   | Session already finalized. |

### GET /api/sessions/{token}/pages/{pageId}/thumbnail

Gets a JPEG preview of a page. Two modes, depending on the `width` parameter:

**Parameters:**

| Parameter | In | Type | Required | Description |
|-----------|-----|------|--------|-------------|
| `width` | query | integer | no | Width in pixels. If missing, serves the pre-stored thumbnail (120px). |

**Without `width`** — serves the thumbnail pre-stored on S3 (fast, 120px by default).
- **Cache-Control:** `max-age=300, private`

**With `width`** (e.g. `?width=800`) — generates a JPEG on the fly from the PDF of the page. Used for the full-page edit popover. Always up to date after an edit (rotation, crop, etc.).
- **Cache-Control:** `no-cache, private`

**Produces:** `image/jpeg`
**Errors:**
- `404 Not Found` — the page or the thumbnail does not exist
- `429` `MERGE_BUSY` — **only in on-the-fly rendering mode** (`width`/`preview`): assembly admission control saturated (bulkhead `merge`). Retryable after `Retry-After`. The pre-stored thumbnail mode (without `width`) is not limited.

---

## Upload

### POST /api/upload/{token}

Uploads a file (image or PDF) to an existing session.

**Multi-page behavior:** if the file is a multi-page PDF, each page is extracted and stored separately with its own thumbnail. Each page can be reordered, deleted and edited on its own (rotation, white balance, perspective correction). An SSE event `upload-complete` is sent for each extracted page.

**Parameters:**

| Parameter | In | Type | Required | Description |
|-----------|-----|------|--------|-------------|
| `token` | path | string | yes | Session token |
| `file` | body (multipart) | file | yes | File to upload (JPEG/PNG image or PDF) |

**Response 200:**

```json
{
  "documentId": "a1b2c3d4-....pdf",
  "message": "Upload successful",
  "expiresAt": 1713694500000,
  "pageId": "page-003",
  "pageIndex": 2,
  "totalPages": 3,
  "thumbnailUrl": "/api/sessions/a1b2c3d4-.../pages/page-003/thumbnail?v=1713694500000",
  "sizeProfile": "S",
  "totalBytes": 245000,
  "maxTotalBytes": 26214400,
  "pagesAdded": 3,
  "errorCode": null
}
```

| Field | Description |
|-------|-------------|
| `pageId` | ID of the last page added |
| `pagesAdded` | Number of pages created (1 for an image, N for a multi-page PDF) |
| `totalPages` | Total number of pages in the session after the upload |
| `thumbnailUrl` | URL of the thumbnail with a cache-buster `?v={epochMillis}` aligned with the page's `lastModifiedAt` |
| `errorCode` | `null` on full success, rejection code otherwise (see table below) |

**Partial upload (200):** under concurrency (multiple selection, second device), a multi-page PDF can be partly accepted: the pages that fit within the limits are attached, the rest is refused under the lock and rolled back from S3. The response stays `200` with `pagesAdded < nombre de pages du PDF` (fewer pages than in the PDF) and `errorCode` carrying the reason for the refusal: `PDF_TOO_MANY_PAGES` (page limit) or `SESSION_SIZE_EXCEEDED` (byte quota).

**Errors:**

Two body shapes, depending on where the rejection comes from: the responses built by `UploadController` (415, 429 page limit, 200 partial) carry the discriminator in `errorCode`; those of `GlobalExceptionHandler` (400 `INVALID_MULTIPART`, 413, 422, 429 `UPLOAD_BUSY`, 503 `ANTIVIRUS_UNAVAILABLE`) carry it in `error`. The front end (`useUpload.js`) reads `error ?? errorCode`.

| HTTP code | Discriminator          | Field       | Condition                                                                |
|-----------|------------------------|-------------|--------------------------------------------------------------------------|
| `400`     | (absent)               | —           | Invalid session — token expired or nonexistent                           |
| `400`     | `INVALID_MULTIPART`    | `error`     | Multipart body refused by the codec: more than one part, or malformed stream. No session is read. |
| `409`     | `SESSION_FINALIZING` / `SESSION_FINALIZED` | `error` | Session being finalized, or finalized: no more pages are accepted; a file already stored for this upload is deleted. |
| `413`     | `FILE_TOO_LARGE`       | `error`     | File above `app.limits.multipart-ceiling` (50 MB), refused by the codec before any processing; writing to disk stops at the ceiling. |
| `413`     | `SESSION_SIZE_EXCEEDED`| `error`     | The page, or the total of a multi-page PDF, would exceed `maxTotalBytes`. Automatic S3 rollback. |
| `415`     | `INVALID_FILE_FORMAT`  | `errorCode` | Extension not in `app.upload.allowed-formats`                            |
| `422`     | `CORRUPT_FILE`         | `error`     | Unreadable / damaged file: neither a PDF nor a decodable image (PDFBox / ImageIO). Not retryable — the user must choose another file. |
| `422`     | `INFECTED_FILE`        | `error`     | File rejected by the antivirus scan (clamd or ICAP). Not retryable.      |
| `429`     | `PAGE_LIMIT_REACHED`   | `errorCode` | `maxPages` reached                                                       |
| `429`     | `PDF_TOO_MANY_PAGES`   | `errorCode` | The PDF has more pages than the remaining slots (pre-check, or refusal under the lock with no page attached) |
| `429`     | `UPLOAD_BUSY`          | `error`     | Admission control saturated (bulkhead) — retryable after `Retry-After`   |
| `503`     | `ANTIVIRUS_UNAVAILABLE`| `error`     | Antivirus scan failed for a technical reason (engine unreachable, timeout, protocol error, ICAP server that does not scan) with `fail-mode: closed`. Retryable after `Retry-After`. |

---

## Documents (OIDC proxy)

Endpoint for **host applications** (business forms) to fetch the finalized composite PDF. Not called by the SPA — the SPA has its own flow via `preview.pdf`, then passes the `documentId` to the web component via `postMessage`.

### GET /api/documents/{documentId}

Streams the final PDF and deletes it from S3 as soon as the response is written successfully (single consumption).

**Authentication:** OIDC Bearer JWT. The signature is validated against the configured JWKS (`spring.security.oauth2.resourceserver.jwt.jwk-set-uri`), the issuer against `issuer-uri`, and the `aud` claim must contain the value of `app.security.jwt-audience` (default `AEL.TELEVERSE`).

**Parameters:**

| Parameter | In | Type | Required | Description |
|-----------|-----|------|--------|-------------|
| `documentId` | path | string | yes | Identifier of the PDF received via the SSE event `session-complete`. Strict format `<uuid>.pdf` — any other format is rejected with `400`. |
| `Authorization` | header | string | yes | `Bearer <jwt>` |

**Produces:** `application/pdf`

**Response headers:**

| Header | Value |
|--------|--------|
| `Content-Type` | `application/pdf` |
| `Content-Disposition` | `attachment; filename="document.pdf"` |
| `Content-Length` | size of the PDF in bytes |

**Return codes:**

| HTTP code | Condition |
|-----------|-----------|
| `200` | PDF streamed, S3 deletion done right after the response is written |
| `400` | `documentId` does not match the format `<uuid>.pdf` (protection against reading an arbitrary S3 key through the proxy) |
| `401` | JWT missing, badly signed, expired, invalid issuer or missing audience |
| `410` | Document already consumed or nonexistent on S3 |

**Single consumption:** a successful GET deletes the PDF on S3 immediately. A second call returns `410 Gone`. If the response fails (client disconnection mid-stream), the deletion does not happen and a new GET can succeed.

**CORS:** route open to all origins (the security boundary is the JWT). The other routes stay restricted by `app.cors.allowed-origins`.

---

## Size profiles

| Profile | Max session size | Use case |
|--------|-------------------|-------------|
| `S` | 25 MB | Identity document, short proof document |
| `M` | 100 MB | Standard file with several documents |
| `L` | 250 MB | Large file (building permit) |
| `XL` | 500 MB | Exceptional uses |

A single multipart upload cannot exceed **100 MB** (infrastructure ceiling), whatever the profile. L/XL sessions are built by stacking several uploads.

---

## Image processing

### On upload

The backend applies the following processing to uploaded files:

- **Images** (JPEG, PNG): resized to max 1754px (A4 @ 150 DPI), JPEG-compressed at 75%, centered on an A4 page with 0.5 inch margins, 120px JPEG thumbnail generated.
- **Single-page PDF**: stored as is, with thumbnail generation.
- **Multi-page PDF**: split into individual pages (PDFBox Splitter), each page stored separately with its own thumbnail. Each page can then be edited, reordered and deleted on its own.

### Post-upload (on demand)

The user triggers the following processing with a button in the interface, on a page that is already uploaded. The PDF and the thumbnail are recreated on S3.

- **White balance** (`POST .../white-balance`) — neutralizes color casts (tungsten or fluorescent lighting) via OpenCV SimpleWB. Always applied (no prior detection).
- **Perspective correction** (`POST .../deskew`) — automatically detects the document in the image and deskews it into a rectangle via OpenCV (Canny + findContours + warpPerspective). If detection fails, the page stays unchanged (`applied: false`).
- **Automatic crop** (`POST .../crop`) — detects the document and crops to its bounding rectangle (boundingRect). Keeps the original pixels, no resampling. Complements deskew.
- **Rotation** (`POST .../rotate?direction=cw|ccw`) — 90° clockwise or counterclockwise rotation via Java 2D. No OpenCV dependency.

---

## Configuration

Application properties under the `app.*` prefix:

| Property | Default | Description |
|-----------|--------|-------------|
| `app.session-ttl` | `PT15M` | Lifetime of a session (renewed on each upload) |
| `app.cleanup-interval` | `PT1M` | Cleanup interval for expired sessions (ISO-8601) |
| `app.sse-heartbeat-interval` | `PT15S` | SSE heartbeat interval (ISO-8601) |
| `app.finalize-timeout` | `PT2M` | Timeout for the PDF merge |
| `app.thumbnail-width` | `120` | Thumbnail width in pixels |
| `app.limits.max-pages` | `100` | Max number of pages per session |
| `app.limits.multipart-ceiling` | `50MB` | Max size of a file per upload, enforced by the codec via `spring.webflux.multipart.max-disk-usage-per-part` |
| `app.limits.profiles.{S,M,L,XL}.max-total-size` | variable | Max size per profile |
| `app.security.enabled` | `true` | Enables the Spring Security chain (JWT on `/api/documents/**`). `false` in dev. |
| `app.security.jwt-audience` | `AEL.TELEVERSE` | Expected audience in the JWT `aud` claim |
| `spring.security.oauth2.resourceserver.jwt.jwk-set-uri` | — | JWKS URL (env `JWK_SET_URI`) |
| `spring.security.oauth2.resourceserver.jwt.issuer-uri` | — | Expected issuer (env `ISSUER_URI`) |
