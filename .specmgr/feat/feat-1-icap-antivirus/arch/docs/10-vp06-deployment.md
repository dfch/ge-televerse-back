## 10. VP06 Deployment view

Written for: platform operations, infrastructure engineers.

Models: the deployment views `deploy-prod` (clamd engine, origin Inferred), `deploy-prod-icap` (ICAP engine, origin Proposed), `deploy-icap-test` and `deploy-dev`. The production manifests and the production image are in a private repository; this view describes what this repository requires of them.

### 10.1 Concerns

- Runtime platform: Kubernetes in the State data centre; a Java 21 image that must contain `gs`; Hazelcast cluster in its own namespace; S3 on premises; antivirus service; identity provider.
- Hardware and hosting: the README gives the rule `app.ghostscript.workers = vCPU - 1` (12 in preprod); pod CPU and memory are not stated (M-04).
- Third-party software: Ghostscript in the image; ClamAV and c-icap (contract in `src/test/docker/icap/README.md`); Hazelcast members 5.x compatible with the 5.4.0 client.
- Network: business port 8080 (HTTP; HTTPS is available with `server.ssl.*` and a PKCS12 keystore, off by default) behind the firewall and the load balancer without session affinity; management port 9000 inside the cluster only; Hazelcast, S3, clamd 3310 and ICAP 1344 inside the State network.

### 10.2 Perspectives

| Perspective | Weight | The view shows | Status |
|-------------|--------|----------------|--------|
| PE | Primary | Sizing against load: Ghostscript workers per vCPU; the README compares `televerse_gs_peak_rss_bytes` with the pod's memory limit. Pod sizes, number of pods, network capacity and headroom: not stated (M-04) | Partly |
| CO | Primary | Compatibility by version: Java 21; Hazelcast client 5.4.0 against the cluster's members; ClamAV 1.5 and c-icap 0.5.10 with c-icap-modules 0.5.7 are tested (test stack); the production versions of Ghostscript, ClamAV and c-icap are not known from this repository (M-14). Operation next to other software: the antivirus service is shared with other applications (Inferred) | Partly |
| RE | Primary | Availability and recovery targets: not stated (M-02). Nodes without a redundant counterpart: none inside the system (backend pods 2..N, clamav-svc 2 replicas, ICAP pods 2..N proposed); the external services' redundancy is their owners'. Failure domains: one data centre (`failure.domain.region` on the data centre node); no second site. Detection: kubelet liveness and readiness, `televerse.av.available`. Recovery of state: sessions are short-lived and lost if the Hazelcast cluster loses them. Behaviour when an external system is unavailable: antivirus, uploads refused (fail-mode closed); Hazelcast or S3, requests fail. Failure tests: the live ICAP tests with a no-engine server; no other failure tests (finding A-02) | Partly |
| SE | Primary | Zones and trust boundaries: internet, State network, cluster, DMZ at the firewall (properties `trust.boundary`); crossings marked on the relationships. Hardening of nodes and image: non-root user (UID 185), base image maintained by the platform (SECURITY.md). Secrets: platform secrets as environment variables. Management interfaces: port 9000 inside the cluster (DEC c105602f-0eb8-410a-a1a8-e99ad37b000b) | Answered |
| FL | Primary | Scaling by instances: backend pods (count `2..N`; autoscaling mentioned in code comments, the rule is not stated, M-04); antivirus replicas. Binding to the platform: Kubernetes DNS discovery for Hazelcast, environment variables; moving elsewhere needs Hazelcast, S3 and an antivirus service | Partly |
| LO | Primary | Site of each node: the State data centre (`failure.domain.region` = geneva, Inferred); links between sites and a disaster recovery site: none described (M-02) | Partly |
| MA | Secondary | Rebuilding an environment from its description: the test stack is fully described in `compose.yaml`; production is described in the private repository (M-13) | Partly |
| RG | Secondary | Third parties that host or operate nodes: none outside the State is described (Inferred) | Answered |
| RS | Secondary (added) | Deployment choice that follows from cost: a shared ClamAV service instead of a sidecar per pod saved about 30 GB of memory in the cluster (README) | Answered |
