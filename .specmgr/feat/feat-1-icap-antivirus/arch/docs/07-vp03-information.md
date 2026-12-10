## 7. VP03 Information view

Written for: backend developers, data protection and compliance, operators of Hazelcast and S3.

Models: the custom view `information` (data items, owner, key, lifetime) and the code-level class diagram of the session domain model (section 12). C4 has no information construct; the custom elements are an addition of this model.

### 7.1 Concerns

- Structure and content: `UploadSession` (token, documentId, size profile, pages, status, origin IP, expiry), `PageInfo` (page id, S3 key, file name, content type, size, hash, previous versions), `OriginatorBinding`, `UploadEvent`, thumbnails, page PDFs, the final PDF. Uploaded files exist only in memory until they are converted. The final PDF can carry a download name chosen at finalization (`fileName` in the body of `POST /sessions/{token}/finalize`), cleaned by `SessionController` and stored as the S3 object metadata `original-filename`.
- Ownership: session state is owned by SessionService in Hazelcast; documents by StorageService on S3 (DEC 3f1cd951-ecbd-4ccf-a2f4-ac55a55ca3dc).
- Identifiers: the session token is a random UUID; the documentId is `<uuid>.pdf` and is also the S3 key of the final PDF; page ids are allocated per session under the lock.
- Flow: upload, then scan, conversion, S3 write and session update; finalize, then merge to the final PDF; retrieval, then deletion.
- Timeliness and retention: session TTL 5 minutes, renewed by each mutation; thumbnails 30 minutes; pages deleted at explicit delete, expiry and eviction; the final PDF deleted after one retrieval.

### 7.2 Perspectives

| Perspective | Weight | The view shows | Status |
|-------------|--------|----------------|--------|
| CO | Primary | Data shared with other systems: the final PDF and the documentId with the host application (the system is master until retrieval); no other exchange. Formats: PDF, JSON over REST and SSE; versions follow the API (M-10) | Partly |
| RE | Primary | Consistency: session mutations are serialized by a cluster-wide lock per token; page writes go to S3 before the session refers to them, with rollback of S3 objects when the session update fails. Recovery point: none is needed for sessions (short-lived); the final PDF lives until retrieval; S3 durability is the platform's (M-02) | Partly |
| SE | Primary | Classification: documents and the final PDF are personal data; the origin IP is personal data; no classification scheme is stated (M-07). Access: token holder for session data, JWT for the final PDF. Protection of stored data: encryption at rest of S3 and Hazelcast is not stated (M-08). No tenant data separation | Partly |
| MA | Primary | Writers: SessionService writes sessions and originator bindings; StorageService writes page PDFs and the final PDF; ThumbnailCacheService writes thumbnails. Schema change: sessions are JSON (`HazelcastJsonValue`) and records with defaults for missing fields, so a field can be added without a migration; removing or renaming a field affects running sessions for at most their TTL. No elements are coupled through shared stored data except through these services | Answered |
| RG | Primary | Personal data: documents, file names, origin IP. Retention: minutes to hours in practice (session TTL; final PDF until retrieval). Deletion: explicit, at expiry and eviction, and after retrieval; final PDFs never retrieved rely on an S3 lifecycle rule on the operations side (code comment in SessionService), which is not stated (M-07). Place of storage required by law: not stated (M-07) | Partly |
| FS | Secondary | The entity per information need: see 7.1 | Answered |
| PE | Secondary | Volumes: at most 20 pages and up to 200 MB per session (profile XL); thumbnails about 8 KB each. Expected number of sessions: not stated (M-04) | Partly |
| IC | Secondary | What the user sees is pushed by SSE events after each change; thumbnails carry a cache-buster aligned with the page's `lastModifiedAt` | Answered |
| FL | Secondary | Beyond the expected volume: Hazelcast map size grows with sessions; thumbnail map needs eviction configured on the members (README) | Answered |
| LO | Secondary | All data in the State data centre (Inferred); no replication between sites is described | Answered |
