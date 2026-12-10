## 3. Principles and decisions

Each adopted principle and each significant decision is a specmgr decision document (DEC) under `docs/dec/en/`. They were recorded on 2026-12-10 from the existing design (origin Inferred, except where noted). All are accepted. Thirteen are adopted from the code, which is the decision of its maintainers (République et canton de Genève); DEC 8dcb4b20-ea4b-4404-b265-b8b6ea7de618 is a decision of FEAT feat-1, accepted after its Phase 170.

### 3.1 Adopted principles

| Principle | DEC | Scope | Where it is applied |
|-----------|-----|-------|---------------------|
| PR04 Explicit interfaces | DEC 67dbfeeb-0075-4076-9ab1-be6d4114546d | General | VP01 interface catalogue, VP02 `MalwareScanner`, OpenAPI |
| PR06 Defence in depth | DEC e25db15e-85d1-46f3-903a-192fcbc848fc | General | Threat model (section 4.2), VP02 and VP06 Security cells |
| PR07 Fail-safe defaults | DEC 0d3666b3-7545-4762-9ece-2277af259692 | General | VP02 antivirus policy, VP04 canary state |
| PR14 Stability patterns | DEC 3bdaf8ca-c7ca-42e4-9b61-f456524a989d | General | VP04 bulkheads and bounded schedulers, VP06 and VP07 Reliability |
| PR15 Simplicity | DEC d7b79211-1839-474f-9158-6d318d8481a2 | General | VP05 dependency rules, FEAT feat-1 REQ-013 |
| PR16 Observability | DEC 6d809cf0-6092-4fc9-b836-93ee2eaccb55 | General | VP07 monitoring, VP05 instrumentation |
| PR17 Single source of truth | DEC 3f1cd951-ecbd-4ccf-a2f4-ac55a55ca3dc | General, mainly VP03 | VP03 ownership, VP04 shared state |

Not adopted: PR01 to PR03, PR05, PR08 to PR13. PR09 to PR12 (dependency rules of Martin) are not adopted because no recorded check of source dependencies exists; a structure model alone is no evidence for them. PR08 (least privilege) is applied by the platform (the container runs as a non-root user, `SECURITY.md`), not decided in this repository.

Conflict recorded: PR15 (simplicity) against PR04 (explicit interfaces) at the antivirus boundary. Resolution: an interface (`MalwareScanner`) exists because two implementations exist; no other abstraction was added for FEAT feat-1.

### 3.2 Architecture decisions

| Decision | DEC | Principles followed |
|----------|-----|---------------------|
| Stateless backend pods with shared state in Hazelcast | DEC ce37533b-fe47-4dc5-b14b-cbbd912c3c48 | PR17, PR14 |
| One antivirus scan before any processing, engine clamd or ICAP | DEC 50cb5fb3-3a0d-4a24-92a1-a7237c3da791 | PR07, PR04, PR06 |
| ICAP engine: probe with an EICAR canary, a not-scanning state and the `ISTag` of a c-icap without engine (origin Extracted, FEAT feat-1) | DEC 8dcb4b20-ea4b-4404-b265-b8b6ea7de618 | PR07 |
| Ghostscript as a bounded child process, PDFBox as fallback | DEC 2581f579-c832-4b27-b5a5-0e150e25ddee | PR14, PR06 |
| Host application pulls the final PDF once, with an OIDC token | DEC bef27c27-93e4-484d-a976-dc0c68c84a16 | PR06, PR04 |
| Management endpoints on a separate port | DEC c105602f-0eb8-410a-a1a8-e99ad37b000b | PR16, PR06 |
| S3 client ignores the platform's proxy settings | DEC 37d56f6b-1adb-4cd0-8ca6-5f2973be7e7d | PR14 |

The smaller decisions of FEAT feat-1 (for example the dropped per-answer ISTag check) stay in the feature plan's Decisions Made.

Trade-off recorded: Reliability against Security for the antivirus. Fail-mode `closed` makes the antivirus an availability dependency of uploads; the decision gives Security the priority, and `open` is left to operations as an explicit choice (DEC 0d3666b3-7545-4762-9ece-2277af259692).
