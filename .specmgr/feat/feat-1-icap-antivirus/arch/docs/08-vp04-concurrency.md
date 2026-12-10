## 8. VP04 Concurrency view

Written for: backend developers, testers, operators who size the pods.

Models: the custom view `concurrency` (tasks and synchronization inside one pod; C4 has no construct inside a process, so the custom elements are an addition of this model), the sequences `seq-upload` (between processes and pods), `seq-icap-scan` and `seq-icap-probe` (FEAT feat-1), and the deployment views for the number of pods.

### 8.1 Concerns

- Task structure: Reactor Netty server event loops; the shared `boundedElastic` scheduler for blocking and CPU work; the dedicated `gs-worker` scheduler (12 threads) and one Ghostscript process per job; the Spring scheduling pool (5 threads) for the antivirus re-probe, SSE heartbeat, session cleanup, rate-limiter eviction and temporary file monitor; the Hazelcast client event thread; the Reactor Netty client loops that run the ICAP connections.
- Mapping of elements to tasks: controllers and the reactive pipeline on the event loop; SessionService critical sections, SHA-256, PDFBox, OpenCV, ONNX and clamd calls on `boundedElastic`; GhostscriptService on `gs-worker`; AntivirusService probes on the scheduling pool (the first at startup); IcapScanner I/O on the client loops.
- Interprocess communication: HTTP and SSE with clients; Hazelcast client protocol; ITopic for cross-pod events; S3 API; clamd and ICAP over TCP; process start and files for Ghostscript.
- State management and synchronization: session state in Hazelcast under a lock per token; the canary state and the last ICAP options in volatile and atomic fields of IcapScanner; bulkheads as semaphores.
- Startup and shutdown: the antivirus probe runs at startup and sets the availability before uploads are scanned; graceful server shutdown (`server.shutdown: graceful`); SSE sinks completed at shutdown.

### 8.2 Perspectives

| Perspective | Weight | The view shows | Status |
|-------------|--------|----------------|--------|
| PE | Primary | Task structure and mapping: 8.1. Contention: the session lock per token (wait 2 s, lease 30 s); bulkheads 8 uploads, 8 edits, 100 merges, 100 finalizations per pod (wait 0.2 s); `gs-worker` 12 threads with queued tasks capped at 50 per thread; S3 client pool 100 connections, 200 pending; scheduling pool 5 threads. Cost of interprocess communication: one Hazelcast round trip per lock and update; one ICAP connection per scan (no pooling, by design, REQ-007) | Answered |
| RE | Primary | Failed task: a timeout or error in a scan becomes a technical failure decided by the fail-mode; a Ghostscript process is killed after 15 s; a lock not obtained in 2 s gives a retryable error. Startup order: probe before scanning; shutdown: graceful. Protection of shared state: Hazelcast lock (thread-affine, lock and unlock on one `boundedElastic` thread); deadlock avoided by one lock per request and bounded waits. Delivery: ITopic events are at most once; a lost event is repaired when the client next reads the session (Inferred). Exhaustible resources and their limits: memory per upload (bulkhead), Ghostscript processes (bounded scheduler), connections (S3 pool) | Answered |
| SE | Secondary (added) | The canary state that decides whether uploads may be scanned is a volatile field written by the probe and by scans and read by every scan; its transitions are covered by `IcapScannerTest`. A race between a probe and concurrent scans can let a scan read the previous state for the duration of one request (Inferred) | Answered |
| FS | Secondary | Same result under concurrency: concurrent uploads to one session get distinct page ids under the lock; a duplicate upload is refused from the session snapshot before the scan, and on the image path again under the lock; on the PDF path two strictly concurrent identical uploads can both be attached (Extracted from the comments of `UploadController`) | Partly |
| MA | Secondary | How concurrency defects are found: thread-name tests (ACC-008 of FEAT feat-1: no blocking call on an event-loop thread), `SchedulingPoolTest`, the live ICAP tests; no stress or race test suite (finding A-02) | Partly |
| FL | Secondary | Limits to scaling out: the Hazelcast lock per session token (per session, not global), the shared antivirus service, the per-IP binding map | Answered |
| LO | Secondary | All pods and services in one data centre (Inferred); clock differences matter only for TTLs handled by Hazelcast | Answered |
