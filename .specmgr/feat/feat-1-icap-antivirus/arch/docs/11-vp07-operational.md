## 11. VP07 Operational view

Written for: platform operations, support, service owners.

Models: the container view `operations` (monitoring, probes, alerting) and the sequence `seq-icap-probe`. Monitoring design: Actuator on port 9000 with health groups and Prometheus meters (DEC 6d809cf0-6092-4fc9-b836-93ee2eaccb55). Installation, migration and support procedures are not in this repository.

### 11.1 Concerns

- Installation and upgrade: the image and the manifests come from the private repository; configuration through environment variables listed in the README.
- Functional and data migration: none needed for sessions (short-lived, JSON with defaults); the antivirus engine is switched by `ANTIVIRUS_ENGINE`.
- Monitoring and alerting: liveness, readiness, `televerse_*` meters; the README names one alert (`televerse_av_available` at 0 for more than 1 minute).
- Configuration management: `application.yml` defaults, environment overrides, indexed variables for the size profiles (start fails on gaps).
- Backup and restore: no persistent data owned by the system beyond the final PDF until retrieval; S3 and Hazelcast backups are their owners'.

### 11.2 Perspectives

| Perspective | Weight | The view shows | Status |
|-------------|--------|----------------|--------|
| RE | Primary | Monitoring and alerting: 11.1; only the antivirus alert is stated; alert rules for Hazelcast, S3 and errors are not in the repository (M-15). Backup and restore with restore tests: not applicable to the system's own data; for S3 and Hazelcast the owners'. Incident handling and recovery analysis: not stated (M-15). Operational control: start and stop by Kubernetes; switch of the antivirus engine by configuration | Partly |
| SE | Primary | Privileged operator access, patch and vulnerability management, rotation of secrets, security monitoring: patching through the platform's base image and the dependency process of SECURITY.md (Qualification, Livraison, Dépendances); rotation of a leaked secret described in SECURITY.md; regular rotation and security monitoring not stated (M-15) | Partly |
| MA | Primary | Configuration management: 11.1. Diagnosis in operation: logging topics, meters, health details shown (`show-details: always` on the management port). Support model and escalation: SECURITY.md for vulnerabilities; otherwise not stated (M-15) | Partly |
| FL | Primary | Installation and upgrade steps, duration and rollback: in the private repository (M-13). Operation in third-party environments: none | Partly |
| RS | Primary | Operating staff, skills, support hours, agreement and effort: not stated (M-09) | Missing input (M-09) |
| PE | Secondary | Monitored performance measures: scan durations, Ghostscript durations and memory, bulkhead free slots, S3 pool, thumbnail cache hits; targets and capacity trend: not stated (M-03, M-04) | Partly |
| CO | Secondary | Fit to the operations tooling: Prometheus format, Kubernetes probes | Answered |
| IC | Secondary | Operator interfaces: Actuator endpoints and the platform's dashboards; no administration interface of its own | Answered |
| RG | Secondary | Operational obligations (retention, reporting, records): not stated (M-07) | Missing input (M-07) |
| LO | Secondary | Operation and support across sites or time zones: one site, local support (Inferred) | Answered |
