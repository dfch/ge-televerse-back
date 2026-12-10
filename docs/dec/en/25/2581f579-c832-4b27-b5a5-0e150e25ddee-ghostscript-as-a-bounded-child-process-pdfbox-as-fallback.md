---
classification: null
created: '2026-12-10T09:04:40.255+01:00'
id: 2581f579-c832-4b27-b5a5-0e150e25ddee
status: accepted
type: dec
updated: '2026-12-10T09:37:32.160+01:00'
version: 1.0.0
---

# Ghostscript as a bounded child process, PDFBox as fallback

## Context and Problem Statement

Uploaded PDFs are recompressed and split into one PDF per page. PDFBox alone damages subset fonts when it splits; Ghostscript splits correctly but is a native program that uses much memory and can hang.

## Decision Drivers

- Correct page splitting.
- Memory of the pod (Ghostscript RSS per process).
- No blocking on the Netty event loop.
- The application must still work when `gs` is missing (development on Windows, an image without gs).

## Considered Options

Run `gs` as a child process on a dedicated bounded scheduler, with PDFBox as fallback; PDFBox only; a separate conversion service.

## Decision Outcome

`GhostscriptService` runs `gs` as a child process with `-dSAFER` and `-dColorConversionStrategy=/LeaveColorUnchanged`, on its own bounded scheduler `gs-worker` (12 threads, queued tasks capped at 50), killed after 15 s. Multi-page PDFs are always split by gs when it is available; a single page is recompressed when it exceeds 200 KB. When gs is missing, `UploadController` splits with PDFBox instead. The production image must contain `gs`.

### Consequences

- The production image is built in a private repository and must embed gs; its version is not known from this repository.
- `app.ghostscript.workers` is sized against the pod's memory with `televerse_gs_peak_rss_bytes`.

### Confirmation

Test: `PdfServiceTest` and the Ghostscript tests run with a real `gs` on PATH (README, section Lancer en local: a split made without `gs` does not reflect production); rendering checks as in `src/test/resources/fixtures/README.md`.

## Roles and Responsibilities

### Accountable

Maintainers of ge-televerse-back, République et canton de Genève (upstream)

### Responsible

- Developers of the backend

### Support

- Maintainers of the production image

### Consulted

### Informed

## Tags

- arch.decision
- origin.inferred

## Source

`service/GhostscriptService.java`; `controller/UploadController.java`; `application.yml` (`app.ghostscript`); README sections Recompression and splitting, and Deployment.

## Related Artifacts

### Decisions

- DEC 3bdaf8ca-c7ca-42e4-9b61-f456524a989d: Adopt principle PR14: stability patterns
- DEC e25db15e-85d1-46f3-903a-192fcbc848fc: Adopt principle PR06: defence in depth

## More Information

Adopted from the code: recorded on 2026-12-10 from the existing implementation of ge-televerse-back, and accepted because that implementation is the decision of its maintainers (République et canton de Genève).

## Updates

<!-- Newest entry first -- prepend new entries directly below this comment. -->

### 2026-12-10 08:37:00.000Z - Accepted

Accepted by the fork owner: the decision is adopted from the code of the upstream maintainers.

### 2026-12-10 08:03:00.000Z - Created

Recorded from the existing design for the architecture model of FEAT feat-1-icap-antivirus.
