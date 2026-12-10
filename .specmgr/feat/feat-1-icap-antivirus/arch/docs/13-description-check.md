## 13. Check of the description as a whole

The architect's check before a review (TXT d08f245d section 7.8). It is a self-check, not a review: a review needs a review type, a requester and an independent team (section 8.1).

### 13.1 Coverage of the matrix

After tailoring (section 2), the seven views carry 61 cells (30 primary, 31 secondary). The four system-level cells are in section 4 (SA set aside).

| View | Cells | Answered | Partly | Missing input |
|------|-------|----------|--------|---------------|
| VP01 Context | 8 | 5 | 1 | 2 |
| VP02 Functional | 8 | 3 | 4 | 1 |
| VP03 Information | 10 | 5 | 5 | 0 |
| VP04 Concurrency | 7 | 5 | 2 | 0 |
| VP05 Development | 9 | 4 | 5 | 0 |
| VP06 Deployment | 9 | 3 | 6 | 0 |
| VP07 Operational | 10 | 3 | 5 | 2 |
| Total | 61 | 28 | 28 | 5 |

Most Partly cells are partly because of a missing input below, not because of a gap in the design.

### 13.2 The six checks

| Check | Result |
|-------|--------|
| Completeness | Every viewpoint has a view; the stakeholders and concerns are listed (section 1.2), but they are Inferred, not confirmed (M-01) |
| Consistency | One model (`workspace.dsl`) holds every element and relationship once; the views and the text use the element names of the model. The SVG images are generated from the same model. Correspondences between the views are the shared elements |
| Traceability | Each architecture decision is a DEC that names its principles and sources (section 3). The decisions are not yet linked to requirements, because the base system has no requirement documents (M-11) |
| Verifiability | Each principle DEC names a test. Quality claims without a target cannot be verified (M-02, M-03, M-04) |
| Understandability | Each view section names the stakeholders it is written for; the static site that `bin/build.sh` builds (`static/index.html`) gives each audience its views |
| Necessity | No element without a need was found. The custom views `information` and `concurrency` are additions of this model and are marked so |

### 13.3 Missing inputs

| ID | Missing input | Needed by | Who can provide it |
|----|---------------|-----------|--------------------|
| M-01 | Confirmed list of stakeholders and their concerns | All views | Product owner, maintainers |
| M-02 | Availability, recovery and disaster recovery targets; availability offered by the external services | VP01, VP03, VP06, VP07 | Product owner, platform operations |
| M-03 | Response-time and throughput targets per endpoint and per external interface | VP01, VP02, VP07 | Product owner |
| M-04 | Capacity target (concurrent users and sessions), pod sizes and count, autoscaling rule, network capacity | VP03, VP06, VP07 | Platform operations |
| M-05 | Resolved 2026-12-10: all 14 decisions accepted (13 adopted from the code, DEC 8dcb4b20-ea4b-4404-b265-b8b6ea7de618 after FEAT feat-1 Phase 170) | Section 3 | — |
| M-06 | Owner who accepts residual security risks; frequency of control verification | Section 4.2 | Security officer |
| M-07 | Applicable data protection law, retention periods, required place of storage, classification scheme, S3 lifecycle rule for unretrieved final PDFs | Section 4.3, VP03, VP07 | Data protection, compliance, operations |
| M-08 | Protocols and encryption in transit and at rest for S3, Hazelcast and clamd in production | Section 4.2, VP03 | Platform operations |
| M-09 | Team, budget, skills, support hours, operating agreement; plan for the loss of a supplier | Section 4.4, VP05, VP07 | Sponsor, product owner |
| M-10 | Versioning policy of the REST API | VP01, VP03 | Maintainers |
| M-11 | Requirements or use cases of the base system | VP02, traceability | Product owner |
| M-12 | Decision on audit logging | VP02 | Security officer |
| M-13 | Content of the private build and deployment repository: pipeline, security tests in the build, environment descriptions, installation and rollback | VP05, VP06, VP07 | State platform team |
| M-14 | Production versions of Ghostscript, ClamAV and c-icap | VP06 | Maintainers of the production image |
| M-15 | Alert rules, incident handling, support and escalation model, rotation of secrets, security monitoring | VP07 | Platform operations |

### 13.4 Findings of the architect

| ID | Type | Severity | Finding |
|----|------|----------|---------|
| A-01 | Risk | Minor | SessionController (about 1340 lines) and SessionService (about 1300 lines) carry many responsibilities; analysability and change risk grow with them (VP02 x MA) |
| A-02 | Weakness | Minor | No failure, stress or race tests beyond the live ICAP tests and the thread-name tests (VP04 x MA, VP06 x RE) |
| A-03 | Weakness | Minor | No performance tests in the repository (VP05 x PE) |

### 13.5 Baseline

Name: GE-Televerse backend architecture description. Version: draft 1. Date: 2026-12-10. Model: `workspace.dsl` and `site.dsl` of this folder. Decisions: the 14 DECs of section 3, all accepted. Images: the SVG documents listed in `svg-ids.json`.
