<!-- source: SECURITY.md@b9d4b9f -->
# Security policy

[Français](SECURITY.md) | **English**

GE-Televerse-Back processes documents uploaded by users as part of administrative
procedures of the State of Geneva. Vulnerability reports are taken seriously and
handled with priority.

## Supported versions

Only the latest published release of the `1.0.x` line receives security fixes. The
`0.x` versions were pre-releases intended for test environments and are no longer
maintained.

| Version | Supported |
|---|---|
| 1.0.x   | ✅ |
| < 1.0   | ❌ |

There is no *backport* to an earlier version: a security fix is delivered in the
current release line, and upgrading to the latest published release is the expected
remediation path.

## Reporting a vulnerability

**Do not open a public issue and do not describe the flaw in a pull request.**
A vulnerability made public before it is fixed exposes the application in production.

Write to the following address: [opensource@etat.ge.ch](mailto:opensource@etat.ge.ch).

Please include, as far as possible:

- a description of the flaw and its estimated impact;
- the steps to reproduce (HTTP requests, sample files, affected version);
- the configuration used, if it differs from the one in the repository;
- any proposed fix or workaround.

**Timelines.** An acknowledgment of receipt is sent within 5 business days. A first
assessment (severity, scope, planned timeline) follows within 15 business days.

**Coordinated disclosure.** We ask you to allow a reasonable delay for the deployment
of the fix before any publication. Unless you ask otherwise, your contribution will
be credited in the release notes.

## Handling of vulnerability fixes

### Assessment

Each report is assessed according to its actual impact on the deployed service, not
according to the raw score of a tool. A CVE that affects a dependency that is present
but whose vulnerable code is never reached is handled as a routine version upgrade;
a flaw that can be exploited without authentication on the upload path is handled as
an emergency.

The following are considered critical, without prejudging other cases: code
execution through an uploaded document, reading or retrieving another user's
document, bypassing the antivirus scan, and bypassing the JWT validation on
`GET /api/documents/{documentId}`.

### Delivery

- The fix is developed in the current release line and delivered as a **patch**
  release (`1.0.x`), unless the fix requires a breaking contract change.
- It is recorded in the [CHANGELOG](CHANGELOG.en.md), under the `Sécurité` section of
  the affected version, with the CVE reference when there is one.
- The commit message has the prefix `fix(sécurité):`, which makes the measure
  traceable in the history.

Two examples from the project history: the Netty upgrade 4.2.14 → 4.2.15 for
CVE-2026-42587 (`netty-codec-http`), delivered in `0.2.15`; and the pre-pentest
hardening of `0.2.14` (anti-DoS bounds on image and PDF processing, `-dSAFER` on the
Ghostscript invocations, multipart ceiling).

### Dependencies

Vulnerabilities in dependencies are detected by **Sonatype Nexus IQ**, on the State's
internal systems (see [SCA](#security-analysis-sast-sca-sbom)). Its findings are
assessed according to the same criteria as above: the reachability of the vulnerable
code decides the urgency, not the score alone.

Security version upgrades are applied to the affected dependency, preferably through
a BOM version property when the library family allows it. For example, the Netty
version is driven by a single property that the Spring Boot BOM uses for all
`io.netty:*` artifacts at once, which avoids leaving one artifact behind during a CVE
fix.

## Security analysis: SAST, SCA, SBOM

The analyses are run by the State's internal integration chain, from a pipeline
shared between projects. Neither this pipeline nor its configuration lives in this
repository: they describe the infrastructure and have therefore stayed on the
unpublished side (see [Where the build chain lives](CONTRIBUTING.en.md#where-the-build-chain-lives)).
In addition, this repository declares **no scan plugin in its own POM**: the scans
are not triggered by a local `mvn verify`.

| Type | Tool | Coverage | Configuration |
|---|---|---|---|
| **SAST** — static analysis of code and quality | SonarQube | Java sources and tests | binary paths declared on the integration chain side; server coordinates and token supplied by the pipeline |
| **IaC / container** — configuration analysis | KICS | production Dockerfile, deployment manifests | exclusions annotated in plain text where they apply (`# kics-scan ignore-line`), with the targeted rule cited in a comment |
| **SCA** — vulnerabilities and licenses of dependencies | Sonatype Nexus IQ | Maven dependencies, transitive ones included | analysis driven by the shared pipeline, on the State's internal systems |
| **SBOM** — software bill of materials | Sonatype Nexus IQ | application image and its dependencies | publication key declared on the integration chain side |

SCA and SBOM therefore come from the same Nexus IQ analysis: the published bill of
materials is the one on which the vulnerabilities were assessed, which avoids the
classic gap between the declared inventory and the dependency tree that was actually
scanned.

The SBOM is produced and published by the internal integration chain; it is not
committed to this repository and is not attached to the tags. A request for the SBOM
of a published release goes through the [contacts](#reporting-a-vulnerability) above.

**Known limitation.** The analyses above live in the State's infrastructure: an
external contributor does not have access to them, and a pull request opened from
outside triggers none of them. Point 4 of the
[open source charter](charte_open_source.en.md) asks that published code also be
submitted to an analysis that is accessible from outside the OCSIN — typically
SonarCloud through a GitHub Action. This setup is still to be done.

## Secrets management

**No secret must appear in this repository, neither in the sources nor in the
history.** In accordance with point 3 of the
[open source charter](charte_open_source.en.md), the notion of a secret is not limited
to passwords: user names, machine names and URLs internal to the State are also
secrets.

### How secrets are supplied to the application

All runtime secrets are injected through environment variables, resolved by the
platform from its own *secret* resources — never from a file in the repository:

- `S3_ACCESS_KEY` / `S3_SECRET_KEY` — object storage credentials
- `JWK_SET_URI` / `ISSUER_URI` — identity provider for JWT validation
- `javax.net.ssl.trustStore` / `javax.net.ssl.trustStorePassword` — TLS truststore,
  set by the base image from platform variables

The versioned `application.yml` file contains only non-sensitive default values and
variable references; it holds no credentials. It declares only the production CORS
origin, which is public — the hosts of the non-production environments are injected
through `APP_CORS_ALLOWED_ORIGINS` and are not versioned.

### What is excluded from the repository

The [`.gitignore`](.gitignore) excludes in particular `/.m2/` — the Maven
`settings.xml`, which holds the credentials of the artifact repository, is entirely
generated by the integration chain and no longer needs to exist in the working tree —
as well as `/docs/security/`, which receives the analysis and penetration test
reports. These documents cannot be published: they describe weaknesses before they
are fixed.

Also outside this repository, by design and not by exclusion: the pipeline
definition, the production Dockerfile and everything that names the State's
infrastructure. These items live in a separate internal repository that references
this one as a submodule (see
[Where the build chain lives](CONTRIBUTING.en.md#where-the-build-chain-lives)).

### If a secret has leaked

A committed secret must be considered compromised as soon as it is pushed, even after
it is deleted: the Git history keeps it, and a public repository is indexed.
The procedure is, in this order:

1. **Revoke and rotate** the affected secret (S3 credentials, artifact repository
   token, etc.) — this is the only action that actually closes the exposure.
2. Report the leak through the [channels above](#reporting-a-vulnerability): a
   residual secret falls under the same procedure as a vulnerability.
3. Purge the history. This operation rewrites the references and is carried out with
   the Development Resources team (OCSIN-DSOL), as the charter provides.

Never settle for a deletion commit: it removes nothing from the history and points
out exactly what to look for.

## Scope

**In scope** — the code of this repository and its runtime behavior: processing of
uploaded files (images and PDF), PDF conversion and splitting, management of sessions
and tokens, access controls of the REST and SSE endpoints, JWT validation of the
document retrieval proxy, default configuration delivered in `application.yml`.


## Measures in place

These mechanisms are documented in the [README](README.en.md); this summary serves to
frame a report and to avoid duplicate reports about intended behavior.

- **Antivirus.** Every uploaded file is scanned before storage, by clamd (INSTREAM)
  or by an ICAP server, depending on `app.antivirus.engine`. In production the
  `fail-mode` is `closed`: if the antivirus is unreachable, or if the canary probe
  shows that the ICAP server does not scan, the upload fails rather than storing an
  unscanned file. A c-icap without engine is refused at its first answer, by its
  `ISTag`, whether one or several instances are behind the address. Known limit: an
  ICAP server that stops scanning in another way, which the `ISTag` does not show,
  is seen only at the next probe. With a single instance behind the address, this
  is at most `app.antivirus.probe-interval` (30 s by default) plus the duration of
  the probe (at most twice `app.antivirus.timeout`); until then, only the files
  that fit in the ICAP preview (1024 bytes for c-icap) pass without being scanned;
  a larger file is refused, and so is every upload of the pod after it. With
  several instances, this bound does not hold. The server contract (start order,
  readiness and liveness probe that scans the canary) prevents these cases (README,
  Antivirus section).
- **File type check.** PDF/image routing is based on the *magic bytes* of the
  content, not on the `Content-Type` declared by the client, and an allowlist of
  formats is applied.
- **Anti-DoS bounds.** Ceilings on the multipart size, the number of pages and the
  image dimensions; rate limiting per IP on session creation; "one session per
  originating IP" lock; admission control (bulkhead) on upload. Ghostscript is
  invoked with `-dSAFER`.
- **Isolation of the management surface.** Actuator is exposed on a port (9000)
  separate from business traffic (8080); `/actuator/**` and the Swagger UI cannot be reached from the Internet.
- **Origin check.** Server-side same-origin lock on the public endpoints, CORS
  restricted to the deployed origins. The session size profile is derived from the
  `Origin` stamped by the browser, not from a value supplied by the client.
- **Retrieval of the final document.** `GET /api/documents/{documentId}` requires an
  OIDC JWT validated through JWKS with the audience `AEL.TELEVERSE`. The call is
  *one-shot*: the PDF is deleted from S3 as soon as the response has been written
  successfully.
- **Container execution.** The application image runs as a non-privileged user
  (UID 185), from a UBI base image maintained by the platform.
- **Data lifecycle.** Sessions have a TTL; S3 pages are purged on explicit deletion,
  on expiry and on eviction. Thumbnails live in a disposable Hazelcast cache, never
  on S3.
