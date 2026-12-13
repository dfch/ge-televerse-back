// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

workspace "GE-Televerse backend" "Architecture overview of ge-televerse-back, with the ICAP antivirus engine of FEAT feat-1-icap-antivirus. Viewpoints and requirements: architecture requirements TXT d08f245d-03d4-4376-9cbd-b00d0dd93ed8 (docs/txt/en/d0/)." {

    model {
        !impliedRelationships "com.structurizr.model.CreateImpliedRelationshipsUnlessAnyRelationshipExistsStrategy"

        properties {
            "baseline" "Architecture description draft 1, 2026-12-10, branch feat-1-icap-antivirus"
            "system.class" "Enterprise application, multi-pod web service"
            "operating.profile" "Production"
            "review.safety.relevant" "no"
            "review.safety.justification" "Document upload and PDF conversion. No physical process is controlled."
        }

        citizen = person "Citizen" "A member of the public who fills in a business form of the State of Geneva and attaches scanned or photographed documents, on a desktop browser or with a phone." {
            properties {
                "origin" "Extracted"
                "provenance" "README.md, Architecture"
            }
        }
        operator = person "Platform operator" "Deploys and runs the platform, watches the alerts and handles incidents." {
            properties {
                "origin" "Inferred"
                "provenance" "README.md, Deployment"
            }
        }

        hostApp = softwareSystem "Host application" "A business form of the State of Geneva. Embeds the GE-Televerse web component and retrieves the final PDF with its OIDC token." {
            tags "External"
            properties {
                "origin" "Extracted"
                "provenance" "README.md, Retrieving the final PDF"
                "trust.boundary" "state-network"
            }
        }
        idp = softwareSystem "Identity provider" "OIDC provider of the State. Issues the JWT of the host applications and publishes the JWKS." {
            tags "External"
            properties {
                "origin" "Extracted"
                "provenance" "application.yml, spring.security.oauth2.resourceserver"
            }
        }
        hazelcast = softwareSystem "Hazelcast cluster" "Shared in-memory data grid, dedicated namespace, Kubernetes DNS discovery. Holds the session state, the originator locks, the thumbnail cache and the upload event topic." {
            tags "External" "Database"
            properties {
                "origin" "Extracted"
                "provenance" "hazelcast-client.yaml, HazelcastConfiguration.java"
            }
        }
        s3 = softwareSystem "S3 object storage" "On-premises S3-compatible object storage. Holds one PDF per page and the final composite PDF." {
            tags "External" "Database"
            properties {
                "origin" "Extracted"
                "provenance" "S3Configuration.java, README.md"
            }
        }
        prometheus = softwareSystem "Prometheus" "Platform monitoring. Scrapes the metrics of the pods and evaluates the alert rules." {
            tags "External"
            properties {
                "origin" "Inferred"
                "provenance" "README.md, Deployment"
            }
        }
        kubernetes = softwareSystem "Kubernetes platform" "Runs the pods, sends the liveness and readiness probes, and scales the backend." {
            tags "External"
            properties {
                "origin" "Inferred"
                "provenance" "README.md, Deployment"
            }
        }

        clamdSvc = softwareSystem "ClamAV service (clamav-svc)" "Shared ClamAV daemon with 2 replicas, default engine. Scans the streams that the backend pushes with INSTREAM on TCP 3310. StreamMaxLength at least the upload ceiling." {
            tags "External" "Engine clamd"
            properties {
                "origin" "Extracted"
                "provenance" "README.md, clamd engine"
            }
        }
        cicap = softwareSystem "c-icap server" "ICAP server (RFC 3507), engine icap of FEAT feat-1. Service avscan, an alias of virus_scan with sizelimit=off and mode=simple. Hands each file to the clamd next to it. Must start after that clamd. c-icap 0.5.10, c-icap-modules 0.5.7." {
            tags "External" "Engine icap" "Feat-1"
            properties {
                "origin" "Extracted"
                "provenance" "src/test/docker/icap/c-icap, README.md server-side contract"
            }
        }
        clamdSidecar = softwareSystem "clamd next to c-icap" "ClamAV daemon that shares its Unix socket with c-icap. MaxFileSize and MaxScanSize at least the upload ceiling, AlertExceedsMax yes." {
            tags "External" "Engine icap" "Feat-1"
            properties {
                "origin" "Extracted"
                "provenance" "src/test/docker/icap/clamd/clamd.conf"
            }
        }

        televerse = softwareSystem "GE-Televerse" "Lets a citizen add documents to a business form from a desktop or a phone, scans and converts them to one PDF, and hands that PDF to the host application." {
            properties {
                "origin" "Extracted"
                "provenance" "README.md"
            }

            webComponent = container "Web component" "The ge-televerse custom element on the host page. Creates the session and opens the single-page application." "JavaScript custom element, separate repository" {
                tags "Web Browser" "Out of repository"
                properties {
                    "origin" "Extracted"
                    "provenance" "README.md, Architecture"
                    "trust.boundary" "internet"
                }
            }
            spa = container "Single-page application" "Popup on the desktop and upload page on the phone. Shows and edits the pages, and finalizes the session." "Single-page application, separate repository" {
                tags "Web Browser" "Out of repository"
                properties {
                    "origin" "Extracted"
                    "provenance" "README.md, Architecture"
                    "trust.boundary" "internet"
                }
            }
            backend = container "Backend API" "REST API and SSE. Admits, scans and converts the uploads, keeps the session state in Hazelcast, stores the PDFs on S3 and serves the final PDF once. This repository." "Java 21, Spring Boot 4.1 WebFlux, Reactor Netty, port 8080 (API) and 9000 (management)" {
                url "https://github.com/dfch/ge-televerse-back/tree/feat-1-icap-antivirus"
                properties {
                    "decisions" "ce37533b-fe47-4dc5-b14b-cbbd912c3c48"
                    "origin" "Extracted"
                    "provenance" "pom.xml, application.yml"
                }

                group "controller" {
                    sessionCtl = component "SessionController" "Session life cycle, SSE event stream, page edits (deskew, crop, white balance, rotate, undo), thumbnails, preview and finalize." "Spring WebFlux REST controller" {
                        url "https://github.com/dfch/ge-televerse-back/blob/feat-1-icap-antivirus/src/main/java/ch/ge/ael/geteleverse/controller/SessionController.java"
                        properties {
                            "origin" "Extracted"
                            "provenance" "controller/SessionController.java"
                        }
                    }
                    uploadCtl = component "UploadController" "Upload endpoint. Admission, buffering, duplicate check, one antivirus scan per upload, then routing to the PDF or the image branch." "Spring WebFlux REST controller" {
                        url "https://github.com/dfch/ge-televerse-back/blob/feat-1-icap-antivirus/src/main/java/ch/ge/ael/geteleverse/controller/UploadController.java"
                        properties {
                            "origin" "Extracted"
                            "provenance" "controller/UploadController.java"
                        }
                    }
                    documentCtl = component "DocumentController" "Reads the final PDF from S3, sends it to the host application once, then deletes it from S3." "Spring WebFlux REST controller, JWT protected" {
                        url "https://github.com/dfch/ge-televerse-back/blob/feat-1-icap-antivirus/src/main/java/ch/ge/ael/geteleverse/controller/DocumentController.java"
                        properties {
                            "decisions" "bef27c27-93e4-484d-a976-dc0c68c84a16"
                            "origin" "Extracted"
                            "provenance" "controller/DocumentController.java"
                        }
                    }
                    errorHandler = component "GlobalExceptionHandler" "Maps the exceptions to HTTP status codes and error codes, for example 422 INFECTED_FILE, 503 ANTIVIRUS_UNAVAILABLE and 429 with Retry-After." "Spring ControllerAdvice" {
                        url "https://github.com/dfch/ge-televerse-back/blob/feat-1-icap-antivirus/src/main/java/ch/ge/ael/geteleverse/controller/GlobalExceptionHandler.java"
                        properties {
                            "origin" "Extracted"
                            "provenance" "controller/GlobalExceptionHandler.java"
                        }
                    }
                }

                group "config" {
                    securityChain = component "Security filter chain" "JWT resource server for the documents route, CORS, same-origin lock on the other routes, HTTP request logging." "Spring Security WebFlux" {
                        url "https://github.com/dfch/ge-televerse-back/blob/feat-1-icap-antivirus/src/main/java/ch/ge/ael/geteleverse/config/SecurityConfiguration.java"
                        properties {
                            "origin" "Extracted"
                            "provenance" "config/SecurityConfiguration.java, ResourceServerConfiguration.java, CorsConfig.java, SameOriginWebFilter.java"
                        }
                    }
                    admission = component "Admission bulkheads" "Per-pod semaphores: upload 8, edit 8, merge 100, finalize 100, wait 0.2 s. A full bulkhead gives 429 with Retry-After." "Resilience4j Bulkhead" {
                        url "https://github.com/dfch/ge-televerse-back/blob/feat-1-icap-antivirus/src/main/java/ch/ge/ael/geteleverse/config/AdmissionConfig.java"
                        properties {
                            "decisions" "3bdaf8ca-c7ca-42e4-9b61-f456524a989d"
                            "origin" "Extracted"
                            "provenance" "config/AdmissionConfig.java, application.yml app.admission"
                        }
                    }
                    actuator = component "Actuator endpoints" "Health groups (liveness, readiness), info and Prometheus metrics, on the separate management port." "Spring Boot Actuator, Micrometer, port 9000" {
                        url "https://github.com/dfch/ge-televerse-back/blob/feat-1-icap-antivirus/src/main/resources/application.yml"
                        properties {
                            "decisions" "c105602f-0eb8-410a-a1a8-e99ad37b000b"
                            "origin" "Extracted"
                            "provenance" "application.yml management, config/MetricsConfiguration.java"
                        }
                    }
                }

                group "service" {
                    sessionSvc = component "SessionService" "Session state as JSON in the sessions map, cluster-wide lock per token, SSE sinks of this pod, cross-pod event fan-out, cleanup of expired sessions." "Hazelcast client 5.4, Reactor Sinks" {
                        url "https://github.com/dfch/ge-televerse-back/blob/feat-1-icap-antivirus/src/main/java/ch/ge/ael/geteleverse/service/SessionService.java"
                        properties {
                            "decisions" "ce37533b-fe47-4dc5-b14b-cbbd912c3c48,3f1cd951-ecbd-4ccf-a2f4-ac55a55ca3dc"
                            "code.diagram" "code-session-model"
                            "origin" "Extracted"
                            "provenance" "service/SessionService.java"
                        }
                    }
                    originator = component "Originator lock and rate limiter" "Resolves the origin IP from X-Forwarded-For. Token-bucket rate limit on session creation, local to the pod. SessionService writes the binding of one session per origin IP." "X-Forwarded-For parsing, in-memory token bucket" {
                        url "https://github.com/dfch/ge-televerse-back/blob/feat-1-icap-antivirus/src/main/java/ch/ge/ael/geteleverse/service/OriginatorResolver.java"
                        properties {
                            "origin" "Extracted"
                            "provenance" "service/OriginatorResolver.java, service/IpSessionRateLimiter.java"
                        }
                    }
                    storageSvc = component "StorageService" "Buffers the multipart part, writes and reads the page PDFs on S3, and merges the final PDF." "AWS SDK v2 S3 async client on Netty" {
                        url "https://github.com/dfch/ge-televerse-back/blob/feat-1-icap-antivirus/src/main/java/ch/ge/ael/geteleverse/service/StorageService.java"
                        properties {
                            "decisions" "37d56f6b-1adb-4cd0-8ca6-5f2973be7e7d"
                            "origin" "Extracted"
                            "provenance" "service/StorageService.java, config/S3Configuration.java"
                        }
                    }
                    pdfSvc = component "PdfService" "Detects PDF content, converts images to PDF, splits multi-page PDFs and merges pages." "Apache PDFBox" {
                        url "https://github.com/dfch/ge-televerse-back/blob/feat-1-icap-antivirus/src/main/java/ch/ge/ael/geteleverse/service/PdfService.java"
                        properties {
                            "origin" "Extracted"
                            "provenance" "service/PdfService.java"
                        }
                    }
                    gsSvc = component "GhostscriptService" "Recompresses and splits PDFs with gs on its own bounded scheduler and measures the memory of the processes. When gs is missing, UploadController splits with PDFBox instead." "Java ProcessBuilder" {
                        url "https://github.com/dfch/ge-televerse-back/blob/feat-1-icap-antivirus/src/main/java/ch/ge/ael/geteleverse/service/GhostscriptService.java"
                        properties {
                            "decisions" "2581f579-c832-4b27-b5a5-0e150e25ddee"
                            "origin" "Extracted"
                            "provenance" "service/GhostscriptService.java"
                        }
                    }
                    imageSvc = component "Image processing" "Detects the document in a photo, then deskews, crops and white-balances the page." "OpenCV with JavaCPP, ONNX Runtime with the DocAligner model" {
                        url "https://github.com/dfch/ge-televerse-back/blob/feat-1-icap-antivirus/src/main/java/ch/ge/ael/geteleverse/service/PerspectiveCorrectionService.java"
                        properties {
                            "origin" "Extracted"
                            "provenance" "service/PerspectiveCorrectionService.java, DocAlignerDocumentDetector.java, WhiteBalanceService.java"
                        }
                    }
                    thumbSvc = component "ThumbnailCacheService" "Thumbnail cache with a TTL per entry. A miss rebuilds the thumbnail from the page PDF." "Hazelcast IMap" {
                        url "https://github.com/dfch/ge-televerse-back/blob/feat-1-icap-antivirus/src/main/java/ch/ge/ael/geteleverse/service/ThumbnailCacheService.java"
                        properties {
                            "origin" "Extracted"
                            "provenance" "service/ThumbnailCacheService.java"
                        }
                    }
                    avSvc = component "AntivirusService" "Scan policy common to both engines: fail-mode, scan timeout, meters, the televerse.av.available gauge and the scheduled probe." "Micrometer, Spring Scheduled" {
                        url "https://github.com/dfch/ge-televerse-back/blob/feat-1-icap-antivirus/src/main/java/ch/ge/ael/geteleverse/service/AntivirusService.java"
                        tags "Feat-1"
                        properties {
                            "decisions" "50cb5fb3-3a0d-4a24-92a1-a7237c3da791,0d3666b3-7545-4762-9ece-2277af259692"
                            "code.diagram" "code-antivirus-policy"
                            "origin" "Extracted"
                            "provenance" "service/AntivirusService.java"
                        }
                    }
                    clamdScanner = component "ClamdScanner" "clamd protocol: INSTREAM scan and PING probe. Builds a new client after a failed probe, so that DNS is resolved again." "clamav-client library" {
                        url "https://github.com/dfch/ge-televerse-back/blob/feat-1-icap-antivirus/src/main/java/ch/ge/ael/geteleverse/service/ClamdScanner.java"
                        tags "Engine clamd"
                        properties {
                            "code.diagram" "code-antivirus-policy"
                            "origin" "Extracted"
                            "provenance" "service/ClamdScanner.java"
                        }
                    }
                }

                group "service.icap" {
                    icapScanner = component "IcapScanner" "ICAP protocol: RESPMOD with preview and Allow 204, OPTIONS probe, EICAR canary, canary state; refuses a clean answer that carries the ISTag of a c-icap without engine. Opens a new connection for each request." "Reactor Netty TcpClient" {
                        url "https://github.com/dfch/ge-televerse-back/blob/feat-1-icap-antivirus/src/main/java/ch/ge/ael/geteleverse/service/icap/IcapScanner.java"
                        tags "Engine icap" "Feat-1"
                        properties {
                            "decisions" "8dcb4b20-ea4b-4404-b265-b8b6ea7de618"
                            "code.diagram" "code-icap-client"
                            "origin" "Extracted"
                            "provenance" "service/icap/IcapScanner.java"
                        }
                    }
                    icapCodec = component "ICAP codec and vendor profile" "Builds the EICAR canary, encodes RESPMOD and OPTIONS, parses one answer per connection within a 16 KB header bound, decides infected as soon as an infection header of the profile is read, otherwise decides from the status, and knows the ISTag of a c-icap without engine. Cleans header values." "Java" {
                        url "https://github.com/dfch/ge-televerse-back/tree/feat-1-icap-antivirus/src/main/java/ch/ge/ael/geteleverse/service/icap"
                        tags "Engine icap" "Feat-1"
                        properties {
                            "code.diagram" "code-icap-client"
                            "origin" "Extracted"
                            "provenance" "service/icap/EicarCanary.java, IcapRequestEncoder.java, IcapResponseParser.java, IcapVerdicts.java, CIcapClamavProfile.java, IcapText.java"
                        }
                    }
                }
            }

            gs = container "Ghostscript processes" "Child processes of the backend that recompress and split PDFs. At most 12 at a time for each pod, killed after 15 s." "Ghostscript command line, version of the production image not known" {

                url "https://github.com/dfch/ge-televerse-back/blob/feat-1-icap-antivirus/src/main/java/ch/ge/ael/geteleverse/service/GhostscriptService.java"
                tags "Process"
                properties {

                    "decisions" "2581f579-c832-4b27-b5a5-0e150e25ddee"
                    "origin" "Extracted"
                    "provenance" "application.yml app.ghostscript, GhostscriptService.java"
                }
            }
        }

        # Information elements (VP03). C4 has no information construct. These custom elements are an addition of this model, not a convention of the Architecture Model TXT (section 8.1 rates VP03 "none").
        infoUpload = element "Uploaded file" "Information" "Raw bytes, at most 50 MB. A part over 256 KB is written to a temporary file on pod disk while it is received, before any check or scan. Hashed with SHA-256, scanned once. A one-page PDF under the recompression threshold (200 KB) is stored on S3 as received; other uploads are stored only as converted page PDFs. Ghostscript works on temporary files televerse-gs-* on pod disk, deleted after each job." "Information" {
            properties {
                "origin" "Extracted"
                "provenance" "UploadController.java, GhostscriptService.java, PdfService.java, application.yml app.limits, spring.webflux.multipart, app.ghostscript.size-threshold"
            }
        }
        infoSession = element "UploadSession" "Information" "JSON document in the map televerse-sessions. Key: the session token. TTL 5 minutes, renewed by each mutation. Holds the pages, the quotas and the status." "Information" {
            properties {
                "origin" "Extracted"
                "provenance" "model/UploadSession.java, README.md Multi-pod distribution"
            }
        }
        infoPage = element "PageInfo" "Information" "Entry of a session: page id, S3 key, size, content type, content hash and lastModifiedAt." "Information" {
            properties {
                "origin" "Extracted"
                "provenance" "model/PageInfo.java"
            }
        }
        infoOriginator = element "OriginatorBinding" "Information" "Entry of the map televerse-originators. Key: the origin IP. TTL aligned with the session." "Information" {
            properties {
                "origin" "Extracted"
                "provenance" "model/OriginatorBinding.java"
            }
        }
        infoThumb = element "Thumbnail" "Information" "120 px image in the map televerse-thumbnails, TTL 30 minutes. A cache, rebuilt from the page PDF." "Information" {
            properties {
                "origin" "Extracted"
                "provenance" "service/ThumbnailCacheService.java"
            }
        }
        infoEvent = element "UploadEvent" "Information" "Message on the topic televerse-uploads. Delivered to every pod, pushed only by the pod that holds the SSE sink of the token." "Information" {
            properties {
                "origin" "Extracted"
                "provenance" "model/UploadEvent.java"
            }
        }
        infoPurgeClaim = element "Purge claim" "Information" "Entry of the map televerse-purge-claims. Key: the session token. Gives the S3 purge of an expired session to one pod only." "Information" {
            properties {
                "origin" "Extracted"
                "provenance" "service/SessionService.java"
            }
        }
        infoPagePdf = element "Page PDF" "Information" "S3 object, one for each page. Deleted with the session, also when the session expires silently." "Information" {
            properties {
                "origin" "Extracted"
                "provenance" "StorageService.java, SessionService.java expiry listener"
            }
        }
        infoFinalPdf = element "Final composite PDF" "Information" "S3 object named after the documentId. Read once by the host application, then deleted." "Information" {
            properties {
                "origin" "Extracted"
                "provenance" "DocumentController.java"
            }
        }

        # Tasks and synchronization (VP04). C4 has no construct inside a process. These custom elements are an addition of this model, not a convention of the Architecture Model TXT (section 8.1 rates VP04 "none inside a process").
        tEventLoop = element "Netty event loop" "Task" "Reactor Netty server threads, one per CPU core and at least 4. Never blocks. Decodes HTTP and runs the reactive pipeline." "Task" {
            properties {
                "origin" "Extracted"
                "provenance" "AGENTS.md, Reactive only"
            }
        }
        tBulkhead = element "Admission bulkheads" "Synchronization" "Semaphores, not threads. Limits and wait time: see the component Admission bulkheads (VP02)." "Sync" {
            properties {
                "origin" "Extracted"
                "provenance" "AdmissionConfig.java"
            }
        }
        tElastic = element "boundedElastic scheduler" "Task" "Shared Reactor pool for blocking and CPU work: session lock sections, SHA-256, PDFBox, OpenCV and ONNX, clamd scans, S3 helpers." "Task" {
            properties {
                "origin" "Extracted"
                "provenance" "UploadController.java, StorageService.java, SessionService.java"
            }
        }
        tLock = element "Session lock" "Synchronization" "Cluster-wide Hazelcast lock per session token. tryLock waits 2 s, lease 30 s. Thread-affine: lock and unlock run on the same boundedElastic thread." "Sync" {
            properties {
                "origin" "Extracted"
                "provenance" "SessionService.java, application.yml app.session-lock"
            }
        }
        tGsWorker = element "gs-worker scheduler" "Task" "Dedicated bounded scheduler: 12 threads, each with a queue of up to 50 tasks (Reactor queuedTaskCap). Each thread waits for one Ghostscript process." "Task" {
            properties {
                "origin" "Extracted"
                "provenance" "GhostscriptService.java, application.yml app.ghostscript"
            }
        }
        tGsProcess = element "Ghostscript process" "Task" "One operating system process for each Ghostscript job. Limits: see the container Ghostscript processes (VP02)." "Task" {
            properties {
                "origin" "Extracted"
                "provenance" "GhostscriptService.java"
            }
        }
        tSchedPool = element "Spring scheduling pool" "Task" "5 threads named televerse-sched. Runs the antivirus re-probe (30 s; the first probe runs at startup on the thread that creates AntivirusService), the SSE heartbeat (15 s), the session cleanup (1 min), the rate-limiter eviction (10 min) and the temporary file monitor." "Task" {
            properties {
                "origin" "Extracted"
                "provenance" "application.yml spring.task.scheduling, Scheduled methods"
            }
        }
        tIcapConn = element "ICAP connection" "Task" "One TCP connection for each request, non-blocking, on the shared Reactor Netty client loops (TcpResources), not on the server loops. The verdict and the rest of the upload chain continue on that thread. Connect timeout 5 s, probe steps 5 s each, scan timeout 30 s." "Task" {
            tags "Feat-1"
            properties {
                "origin" "Extracted"
                "provenance" "IcapScanner.java, application.yml app.antivirus"
            }
        }
        tCanary = element "Canary state" "Synchronization" "Volatile state UNVERIFIED, SCANNING or NOT_SCANNING. Written by the probe, and by an upload scan that gets a clean answer without 100 Continue for a file larger than the preview or a clean answer with the ISTag of a c-icap without engine. Read by every scan." "Sync" {
            tags "Feat-1"
            properties {
                "origin" "Extracted"
                "provenance" "IcapScanner.java"
            }
        }
        tTopicListener = element "Hazelcast event thread" "Task" "Client event thread that delivers the topic messages and the map expiry events to this pod." "Task" {
            properties {
                "origin" "Extracted"
                "provenance" "SessionService.java"
            }
        }

        # Relationships at system and container level first, so that the implied ones do not multiply.
        citizen -> hostApp "Fills in the business form in" "HTTPS, web browser"
        citizen -> spa "Photographs, uploads and edits pages with" "HTTPS, web browser on desktop or phone"
        hostApp -> televerse "Embeds the web component and retrieves the final PDF from" "Custom element in the DOM, HTTPS with an OIDC JWT"
        hostApp -> webComponent "Embeds" "Custom element in the DOM"
        hostApp -> idp "Obtains a JWT from" "OIDC"
        webComponent -> spa "Opens the popup with the session token" "window.open, URL query"
        spa -> webComponent "Returns the documentId to" "window.postMessage"
        webComponent -> hostApp "Hands the documentId to" "DOM event"
        spa -> backend "Uploads pages, edits the session and receives its events from" "HTTPS/JSON, multipart, Server-Sent Events" {
            properties {
                "trust.boundary.crossing" "yes"
            }
        }
        backend -> hazelcast "Keeps session state, locks, thumbnails and events in" "Hazelcast client protocol, Kubernetes DNS discovery"
        backend -> cicap "Scans uploads and probes" "ICAP RESPMOD and OPTIONS, TCP 1344, TLS optional" {
            tags "Feat-1"
        }
        cicap -> clamdSidecar "Hands each file descriptor to" "clamd Unix socket on a shared volume, FILDES"
        prometheus -> backend "Scrapes the metrics of" "HTTP, port 9000, /actuator/prometheus" {
            tags "Telemetry"
            properties {
                "origin" "Inferred"
            }
        }
        kubernetes -> backend "Probes the liveness and readiness of" "HTTP, port 9000, /actuator/health" {
            tags "Telemetry"
            properties {
                "origin" "Inferred"
            }
        }
        operator -> prometheus "Watches the alerts and the dashboards of" "Alertmanager, web UI" {
            tags "Telemetry"
            properties {
                "origin" "Inferred"
            }
        }
        operator -> kubernetes "Deploys and operates the pods with" "Deployment pipeline in a private repository" {
            properties {
                "origin" "Inferred"
            }
        }

        # Component relationships.
        webComponent -> sessionCtl "Creates a session with" "HTTPS/JSON, POST /api/sessions, Origin header" {
            properties {
                "trust.boundary.crossing" "yes"
            }
        }
        spa -> sessionCtl "Reads, edits and finalizes the session with" "HTTPS/JSON, /api/sessions/{token}/..." {
            properties {
                "trust.boundary.crossing" "yes"
            }
        }
        spa -> sessionCtl "Receives the session events from" "Server-Sent Events, GET /api/sessions/{token}/events" {
            properties {
                "trust.boundary.crossing" "yes"
            }
        }
        spa -> uploadCtl "Uploads a photo or a file with" "HTTPS multipart, POST /api/upload/{token}" {
            properties {
                "trust.boundary.crossing" "yes"
            }
        }
        hostApp -> documentCtl "Retrieves the final PDF with" "HTTPS, GET /api/documents/{documentId}, Bearer JWT" {
            properties {
                "trust.boundary.crossing" "yes"
            }
        }
        securityChain -> idp "Fetches the signing keys from" "HTTPS, JWKS"
        securityChain -> documentCtl "Passes requests with a valid JWT to" "Spring Security WebFilter"
        uploadCtl -> admission "Acquires an upload slot from" "Resilience4j BulkheadOperator"
        sessionCtl -> admission "Acquires an edit, merge or finalize slot from" "Resilience4j BulkheadOperator"
        uploadCtl -> sessionSvc "Reads the session and attaches pages through" "Java call, Mono"
        uploadCtl -> storageSvc "Buffers the part and stores the page PDFs through" "Java call, Mono"
        uploadCtl -> avSvc "Scans each upload through" "Java call, Mono"
        uploadCtl -> pdfSvc "Detects PDF content, counts and splits pages, converts images through" "Java call on boundedElastic"
        uploadCtl -> gsSvc "Recompresses and splits uploaded PDFs through" "Java call, Mono"
        uploadCtl -> thumbSvc "Deletes the thumbnails of a rolled-back upload through" "Java call, Mono"
        uploadCtl -> errorHandler "Signals refused uploads to" "Reactor error signal"
        sessionCtl -> sessionSvc "Reads and changes the session through" "Java call, Mono"
        sessionCtl -> originator "Resolves the origin IP and checks the creation rate with" "Java call"
        sessionCtl -> storageSvc "Edits pages and merges the final PDF through" "Java call, Mono"
        sessionCtl -> thumbSvc "Serves the thumbnails through" "Java call, Mono"
        sessionCtl -> errorHandler "Signals conflicts and refusals to" "Reactor error signal"
        documentCtl -> storageSvc "Reads the whole final PDF and then deletes it through" "Java call, Mono<byte[]>"
        storageSvc -> pdfSvc "Converts images, renders thumbnails and merges PDFs through" "Java call on boundedElastic"
        storageSvc -> thumbSvc "Caches the thumbnails through" "Java call, Mono"
        storageSvc -> imageSvc "Deskews, crops and white-balances pages through" "Java call on boundedElastic"
        gsSvc -> gs "Starts and waits for" "ProcessBuilder, temporary files"
        sessionSvc -> hazelcast "Stores sessions, binds one session for each origin IP, locks tokens and publishes events in" "IMap televerse-sessions, IMap televerse-originators (putIfAbsent with TTL), ITopic televerse-uploads"
        hazelcast -> sessionSvc "Delivers upload events and expiry events to" "ITopic listener, EntryExpiredListener"
        thumbSvc -> hazelcast "Caches thumbnails in" "IMap televerse-thumbnails"
        storageSvc -> s3 "Reads and writes page PDFs and final PDFs in" "S3 API over HTTPS, AWS SDK v2, no proxy"
        avSvc -> clamdScanner "Delegates the clamd protocol to" "MalwareScanner interface"
        avSvc -> icapScanner "Delegates the ICAP protocol to" "MalwareScanner interface" {
            tags "Feat-1"
        }
        icapScanner -> icapCodec "Encodes requests and decides verdicts with" "Java call" {
            tags "Feat-1"
        }
        clamdScanner -> clamdSvc "Scans uploads and pings" "clamd INSTREAM and PING, TCP 3310"
        icapScanner -> cicap "Scans uploads and the EICAR canary with" "ICAP RESPMOD, Allow 204, preview, TCP 1344" {
            tags "Feat-1"
        }
        icapScanner -> cicap "Reads the service options with" "ICAP OPTIONS, TCP 1344" {
            tags "Feat-1"
        }
        prometheus -> actuator "Scrapes the metrics of" "HTTP, port 9000, /actuator/prometheus" {
            tags "Telemetry"
            properties {
                "origin" "Inferred"
            }
        }
        kubernetes -> actuator "Probes the liveness and readiness of" "HTTP, port 9000, /actuator/health" {
            tags "Telemetry"
            properties {
                "origin" "Inferred"
            }
        }
        actuator -> avSvc "Reads the availability gauge of" "Micrometer gauge televerse.av.available" {
            tags "Telemetry"
        }

        # Information relationships (VP03).
        infoUpload -> infoPagePdf "Becomes after scan and conversion" "PDFBox, Ghostscript"
        infoSession -> infoPage "Contains" "JSON array"
        infoPage -> infoPagePdf "Refers to" "S3 key"
        infoPage -> infoThumb "Has a cached" "Key: page id"
        infoOriginator -> infoSession "Locks one session for each IP to" "Session token"
        infoEvent -> infoSession "Reports the changes of" "Session token"
        infoPurgeClaim -> infoPagePdf "Lets one pod delete, after expiry," "putIfAbsent, pod id"
        infoPagePdf -> infoFinalPdf "Are merged at finalize into" "PDFBox merge"

        # Task relationships (VP04).
        tEventLoop -> tBulkhead "Admits each upload and edit through" "Resilience4j semaphore"
        tEventLoop -> tElastic "Hands blocking and CPU work to" "subscribeOn boundedElastic"
        tElastic -> tLock "Takes and releases on the same thread" "IMap tryLock and unlock"
        tElastic -> tGsWorker "Submits recompression and split to" "subscribeOn gs-worker"
        tGsWorker -> tGsProcess "Starts and waits for" "Process waitFor"
        tElastic -> tIcapConn "Opens one for each scan, from the upload chain" "Reactor Netty TcpClient, Mono subscription"
        tSchedPool -> tIcapConn "Runs the probe and the canary and waits for" "Scheduled, Mono block"
        tIcapConn -> tCanary "Updates" "Volatile write"
        tElastic -> tCanary "Reads before each scan" "Volatile read, on the thread of the upload pipeline"
        tTopicListener -> tEventLoop "Emits SSE events through" "Reactor Sinks.Many"

        # Deployment (VP06, VP07).
        production = deploymentEnvironment "Production" {
            prodBrowser = deploymentNode "Citizen device" "Desktop or phone of the citizen." "Web browser" {
                properties {
                    "origin" "Extracted"
                    "trust.boundary" "internet"
                }
                productionWebComponentInst = containerInstance webComponent
                productionSpaInst = containerInstance spa
            }
            prodDataCentre = deploymentNode "State data centre" "On-premises data centre of the State of Geneva." "Data centre" {
                properties {
                    "origin" "Inferred"
                    "provenance" "README.md, Deployment; production manifests live in a private repository"
                    "failure.domain.region" "geneva"
                    "trust.boundary" "state-network"
                }
                prodFirewall = infrastructureNode "State firewall" "Single trusted edge. Sets X-Forwarded-For, the only source of the origin IP." "Firewall" {
                    properties {
                        "origin" "Inferred"
                        "trust.boundary" "dmz"
                    }
                }
                prodCluster = deploymentNode "Kubernetes cluster" "Platform cluster of the State." "Kubernetes" {
                    properties {
                        "origin" "Inferred"
                        "trust.boundary" "cluster"
                    }
                    prodIngress = infrastructureNode "Load balancer" "Spreads requests over the backend pods, without session affinity." "Kubernetes Service and Ingress" {
                        properties {
                            "origin" "Inferred"
                        }
                    }
                    prodBackendPod = deploymentNode "Backend pod" "One pod of the backend. Local disk not shared with the other pods." "Pod, Java 21 image with gs" {
                        instances "2..N"
                        properties {
                            "origin" "Inferred"
                            "failure.domain.placement" "scheduler"
                        }
                        prodBackendInstance = containerInstance backend
                        productionGsInst = containerInstance gs
                    }
                    prodClamavPod = deploymentNode "clamav-svc pod" "Shared ClamAV service, not a sidecar, to save the memory of the signature database." "Pod" {
                        instances 2
                        properties {
                            "origin" "Inferred"
                            "failure.domain.placement" "scheduler"
                        }
                        productionClamdSvcInst = softwareSystemInstance clamdSvc
                    }
                    prodHazelcastNs = deploymentNode "Hazelcast namespace" "Dedicated namespace of the Hazelcast members. Map configuration is set on the members." "Kubernetes namespace" {
                        properties {
                            "origin" "Inferred"
                        }
                        productionHazelcastInst = softwareSystemInstance hazelcast
                    }
                    prodMonitoring = deploymentNode "Monitoring" "Prometheus of the platform." "Kubernetes namespace" {
                        properties {
                            "origin" "Inferred"
                        }
                        productionPrometheusInst = softwareSystemInstance prometheus
                    }
                }
                prodStorage = deploymentNode "Object storage" "On-premises S3 endpoint." "S3-compatible appliance" {
                    properties {
                        "origin" "Inferred"
                    }
                    productionS3Inst = softwareSystemInstance s3
                }
                prodIdentity = deploymentNode "Identity platform" "OIDC provider of the State." "OIDC server" {
                    properties {
                        "origin" "Inferred"
                    }
                    productionIdpInst = softwareSystemInstance idp
                }
                prodHostServers = deploymentNode "Host application servers" "Servers of the business forms." "Application servers" {
                    properties {
                        "origin" "Inferred"
                    }
                    productionHostAppInst = softwareSystemInstance hostApp
                }
            }
            prodBrowser -> prodFirewall "Sends all API calls to" "HTTPS"
            prodFirewall -> prodIngress "Forwards with X-Forwarded-For to" "HTTP"
            prodIngress -> prodBackendInstance "Routes requests to, without session affinity" "HTTP, port 8080"
        }

        productionIcap = deploymentEnvironment "Production with ICAP" {
            icapCluster = deploymentNode "Kubernetes cluster" "Platform cluster of the State, with app.antivirus.engine=icap." "Kubernetes" {
                properties {
                    "origin" "Proposed"
                    "provenance" "FEAT feat-1-icap-antivirus, REQ-009; README.md server-side contract"
                    "trust.boundary" "cluster"
                }
                icapBackendPod = deploymentNode "Backend pod" "One pod of the backend, ANTIVIRUS_ENGINE=icap." "Pod, Java 21 image with gs" {
                    instances "2..N"
                    properties {
                        "origin" "Proposed"
                        "failure.domain.placement" "scheduler"
                    }
                    productionIcapBackendInst = containerInstance backend
                    productionIcapGsInst = containerInstance gs
                }
                icapServerPod = deploymentNode "ICAP pod" "c-icap with its own clamd. They share the clamd socket on a volume; c-icap starts after clamd answers PING." "Pod" {
                    instances "2..N"
                    properties {
                        "origin" "Proposed"
                        "failure.domain.placement" "scheduler"
                    }
                    productionIcapCicapInst = softwareSystemInstance cicap
                    productionIcapClamdSidecarInst = softwareSystemInstance clamdSidecar
                }
                icapHazelcastNs = deploymentNode "Hazelcast namespace" "Dedicated namespace of the Hazelcast members." "Kubernetes namespace" {
                    properties {
                        "origin" "Proposed"
                    }
                    productionIcapHazelcastInst = softwareSystemInstance hazelcast
                }
                icapMonitoring = deploymentNode "Monitoring" "Prometheus of the platform. Alert when televerse_av_available is 0 for more than 1 minute." "Kubernetes namespace" {
                    properties {
                        "origin" "Proposed"
                    }
                    productionIcapPrometheusInst = softwareSystemInstance prometheus
                }
            }
            icapStorage = deploymentNode "Object storage" "On-premises S3 endpoint." "S3-compatible appliance" {
                properties {
                    "origin" "Inferred"
                }
                productionIcapS3Inst = softwareSystemInstance s3
            }
        }

        icapTest = deploymentEnvironment "ICAP test stack" {
            engineGroup = deploymentGroup "With engine"
            noEngineGroup = deploymentGroup "Without engine"
            testHost = deploymentNode "Developer or CI host" "Linux host with Docker. Ports bound to 127.0.0.1." "Linux, Docker" {
                properties {
                    "origin" "Extracted"
                    "provenance" "src/test/docker/icap/compose.yaml, AGENTS.md Tests"
                }
                testSurefire = deploymentNode "Maven Surefire JVM" "Runs IcapScannerLiveTest, IcapNoEngineLiveTest and AntivirusUploadIcapTest, with ICAP_TEST_ENDPOINT and ICAP_TEST_NO_ENGINE_ENDPOINT, and -Dicap.it.required=true." "Java 21, Maven 3.9" {
                    icapTestBackendInst = containerInstance backend engineGroup,noEngineGroup
                }
                testCompose = deploymentNode "Compose project ge-televerse-icap-test" "Test-only containers. clamd uses the test signature Televerse.Test.IcapMarker." "Docker Compose" {
                    testCicapNode = deploymentNode "c-icap" "Published on 127.0.0.1:1344." "Docker container" {
                        icapTestCicapInst = softwareSystemInstance cicap engineGroup
                    }
                    testClamdNode = deploymentNode "clamd" "Socket /run/clamav/clamd.ctl on the shared volume clamd-socket." "Docker container, clamav/clamav pinned by digest" {
                        icapTestClamdSidecarInst = softwareSystemInstance clamdSidecar engineGroup
                    }
                    testNoEngineNode = deploymentNode "c-icap-no-engine" "Published on 127.0.0.1:1345. Empty socket volume: answers OPTIONS and 204 for everything. Profile no-engine." "Docker container" {
                        icapTestCicapInst2 = softwareSystemInstance cicap noEngineGroup
                    }
                }
            }
        }

        development = deploymentEnvironment "Development" {
            devWorkstation = deploymentNode "Developer workstation" "Profile dev: embedded Hazelcast, S3 faked on disk, antivirus off, originator lock off, JWT security off, session rate limit off, permissive CORS. The profile names gswin64c, so gs runs on Windows; on Linux gs is off unless app.ghostscript.binary-name is gs." "Linux or Windows" {
                properties {
                    "origin" "Extracted"
                    "provenance" "application.yml profile dev, AGENTS.md Runtime and config"
                }
                devJvm = deploymentNode "JVM" "mvn spring-boot:run -Dspring-boot.run.profiles=dev. Hazelcast runs embedded in this process." "Java 21" {
                    devBackend = containerInstance backend
                    developmentGsInst = containerInstance gs
                }
                devDisk = infrastructureNode "Local S3 folder" "Folder ~/.ge-televerse/s3-dev written by FakeS3AsyncClient." "File system"
            }
            devBackend -> devDisk "Stores the S3 objects in" "Java file I/O"
        }
    }

    views {
        systemContext televerse "context" "VP01 Context: users, host application and external services of GE-Televerse." {
            include *
            include operator
            autoLayout tb
            properties {
                "stakeholders" "All stakeholders; host application teams; front-end developers; platform operations; security officer"
                "viewpoint" "VP01"
            }
        }

        container televerse "containers" "VP02 Functional: containers of GE-Televerse and their partners, telemetry excluded." {
            include citizen hostApp idp webComponent spa backend gs hazelcast s3 clamdSvc cicap
            exclude "relationship.tag==Telemetry"
            autoLayout tb
            properties {
                "stakeholders" "Architects; backend and front-end developers; testers"
                "decisions" "ce37533b-fe47-4dc5-b14b-cbbd912c3c48,50cb5fb3-3a0d-4a24-92a1-a7237c3da791"
                "viewpoint" "VP02"
            }
        }

        component backend "components-web" "VP02 Functional: web layer, session and storage of the backend." {
            include spa webComponent hostApp sessionCtl uploadCtl documentCtl errorHandler securityChain admission sessionSvc originator storageSvc pdfSvc gsSvc imageSvc thumbSvc avSvc gs hazelcast s3 idp
            autoLayout lr
            properties {
                "stakeholders" "Backend developers; testers"
                "decisions" "ce37533b-fe47-4dc5-b14b-cbbd912c3c48,2581f579-c832-4b27-b5a5-0e150e25ddee,bef27c27-93e4-484d-a976-dc0c68c84a16"
                "viewpoint" "VP02"
            }
        }

        component backend "components-antivirus" "Feat-1, VP02 Functional: antivirus policy, the two scanners and the ICAP codec." {
            include spa uploadCtl errorHandler avSvc clamdScanner icapScanner icapCodec clamdSvc cicap clamdSidecar
            autoLayout lr
            properties {
                "stakeholders" "Backend developers; testers; security officer"
                "decisions" "50cb5fb3-3a0d-4a24-92a1-a7237c3da791,8dcb4b20-ea4b-4404-b265-b8b6ea7de618,0d3666b3-7545-4762-9ece-2277af259692"
                "viewpoint" "VP02"
            }
        }

        component backend "interfaces" "VP01 Context: every external interface of the backend, management port included, with protocol and endpoint." {
            include webComponent spa hostApp idp hazelcast s3 clamdSvc cicap gs prometheus kubernetes sessionCtl uploadCtl documentCtl securityChain actuator sessionSvc storageSvc gsSvc clamdScanner icapScanner
            autoLayout lr
            properties {
                "stakeholders" "Host application teams; front-end developers; platform operations; security officer"
                "decisions" "67dbfeeb-0075-4076-9ab1-be6d4114546d"
                "viewpoint" "VP01"
            }
        }

        component backend "modules" "VP05 Development: components of the backend grouped by Java package." {
            include "element.parent==backend"
            exclude "relationship.tag==Telemetry"
            autoLayout lr
            properties {
                "stakeholders" "Developers; testers; release engineers"
                "decisions" "d7b79211-1839-474f-9158-6d318d8481a2"
                "viewpoint" "VP05"
            }
        }

        custom "information" "VP03 Information" "VP03 Information: data items, where they live and how long. Custom elements: an addition of this model, C4 has no information construct." {
            include "element.tag==Information"
            autoLayout lr
            properties {
                "stakeholders" "Backend developers; data protection and compliance; Hazelcast and S3 operators"
                "decisions" "3f1cd951-ecbd-4ccf-a2f4-ac55a55ca3dc"
                "viewpoint" "VP03"
            }
        }

        custom "concurrency" "VP04 Concurrency" "VP04 Concurrency: threads, schedulers, locks and processes inside one backend pod. Custom elements: an addition of this model, C4 has no construct inside a process." {
            include "element.tag==Task || element.tag==Sync"
            autoLayout lr
            properties {
                "stakeholders" "Backend developers; testers; operators who size the pods"
                "decisions" "3bdaf8ca-c7ca-42e4-9b61-f456524a989d,ce37533b-fe47-4dc5-b14b-cbbd912c3c48,8dcb4b20-ea4b-4404-b265-b8b6ea7de618"
                "viewpoint" "VP04"
            }
        }

        dynamic televerse "seq-upload" "VP04 Concurrency between processes: phone upload, delivered to the desktop over another pod." {
            webComponent -> backend "POST /api/sessions, Origin of the host form"
            webComponent -> spa "Opens the popup with the token"
            spa -> backend "Subscribes to the SSE events (pod A)"
            citizen -> spa "Scans the QR code on the phone and picks a PDF"
            spa -> backend "Uploads the PDF (pod B, no session affinity)"
            backend -> cicap "Scans the file before any processing (ICAP engine; clamd alike)"
            backend -> gs "Recompresses and splits the PDF (multi-page: always; one page: over 200 KB)"
            backend -> s3 "Stores the page PDF"
            backend -> hazelcast "Attaches the page under the token lock, publishes UploadEvent"
            hazelcast -> backend "Delivers UploadEvent to pod A"
            backend -> spa "Pushes upload-complete over SSE"
            autoLayout lr
            properties {
                "stakeholders" "Developers; testers; architects"
                "decisions" "ce37533b-fe47-4dc5-b14b-cbbd912c3c48"
                "viewpoint" "VP04,VP02"
                "plantuml.sequenceDiagram" "true"
            }
        }

        dynamic televerse "seq-finalize" "VP04 and VP02: finalize under the token lock, hand over the documentId, retrieve the PDF once." {
            spa -> backend "POST /finalize"
            backend -> hazelcast "Freezes the session under the token lock"
            backend -> s3 "Merges the page PDFs and stores the final PDF"
            backend -> spa "Pushes session-complete with the documentId over SSE"
            spa -> webComponent "postMessage(documentId)"
            webComponent -> hostApp "Hands over the documentId"
            hostApp -> idp "Obtains a JWT"
            hostApp -> backend "GET /api/documents/{documentId} with the JWT"
            backend -> s3 "Reads the final PDF, sends it, then deletes it (single use)"
            autoLayout lr
            properties {
                "stakeholders" "Developers; host application teams"
                "decisions" "bef27c27-93e4-484d-a976-dc0c68c84a16"
                "viewpoint" "VP04,VP02"
                "plantuml.sequenceDiagram" "true"
            }
        }

        dynamic backend "seq-icap-scan" "Feat-1, VP02 and VP04: one upload scanned through ICAP." {
            spa -> uploadCtl "POST /api/upload/{token}"
            uploadCtl -> sessionSvc "Loads the session off the event loop; the controller checks the page limit and the extension"
            uploadCtl -> admission "Acquires an upload slot (8 per pod) for the rest of the chain"
            uploadCtl -> storageSvc "Buffers the part (at most 50 MB); the controller hashes it to refuse a duplicate"
            uploadCtl -> avSvc "Scans the bytes (scan timeout 30 s)"
            avSvc -> icapScanner "Scans; refused at once unless the canary state is SCANNING"
            icapScanner -> icapCodec "Encodes RESPMOD with Allow 204 and the announced preview"
            icapScanner -> cicap "Sends the preview; for a file larger than the preview, gets 100 Continue and sends the rest (a smaller file fits in the preview, ieof)"
            cicap -> clamdSidecar "Hands over the file descriptor"
            icapScanner -> icapCodec "Decides: an infection header is infected at once; 204, or 200 with HTTP 200 and a complete body, is clean unless it carries the ISTag of a c-icap without engine; an HTTP status other than 200 is infected; anything else is a technical failure"
            uploadCtl -> errorHandler "Infected: 422 INFECTED_FILE. Failure with fail-mode closed: 503"
            uploadCtl -> pdfSvc "Clean: detects PDF content and counts the pages"
            uploadCtl -> gsSvc "PDF: recompresses and splits into pages"
            uploadCtl -> sessionSvc "For each page: reserves the page id under the token lock; an image is converted to one PDF page after this step"
            uploadCtl -> storageSvc "For each page: stores the page PDF on S3 and caches the thumbnail"
            uploadCtl -> sessionSvc "For each page: attaches the page under the token lock"
            autoLayout lr
            properties {
                "stakeholders" "Backend developers; testers; security officer"
                "decisions" "50cb5fb3-3a0d-4a24-92a1-a7237c3da791"
                "viewpoint" "VP02,VP04"
                "plantuml.sequenceDiagram" "true"
            }
        }

        dynamic backend "seq-icap-probe" "Feat-1, VP04 and VP07: the scheduled probe with the EICAR canary." {
            avSvc -> icapScanner "Probes at startup, then every 30 s on the scheduling pool"
            icapScanner -> cicap "OPTIONS: Preview, ISTag, Options-TTL, Max-Connections (5 s)"
            icapScanner -> icapCodec "Builds the EICAR canary at run time and encodes its RESPMOD"
            icapScanner -> cicap "Scans the canary (5 s)"
            cicap -> clamdSidecar "Scans the canary"
            icapScanner -> icapCodec "Decides the canary verdict; IcapScanner then sets SCANNING (infected) or NOT_SCANNING (clean: uploads refused)"
            actuator -> avSvc "Reads televerse.av.available (1 or 0)"
            prometheus -> actuator "Scrapes; alert when 0 for more than 1 minute"
            autoLayout lr
            properties {
                "stakeholders" "Backend developers; platform operations"
                "decisions" "8dcb4b20-ea4b-4404-b265-b8b6ea7de618"
                "viewpoint" "VP04,VP07"
                "plantuml.sequenceDiagram" "true"
            }
        }

        deployment * production "deploy-prod" "VP06 Deployment: production with the default clamd engine." {
            include *
            autoLayout tb
            properties {
                "stakeholders" "Platform operations; infrastructure engineers"
                "decisions" "ce37533b-fe47-4dc5-b14b-cbbd912c3c48,c105602f-0eb8-410a-a1a8-e99ad37b000b"
                "viewpoint" "VP06"
            }
        }

        deployment * productionIcap "deploy-prod-icap" "Feat-1, VP06 Deployment: production with the ICAP engine, as the server-side contract requires." {
            include *
            autoLayout tb
            properties {
                "stakeholders" "Platform operations; operators of the ICAP server"
                "decisions" "50cb5fb3-3a0d-4a24-92a1-a7237c3da791,8dcb4b20-ea4b-4404-b265-b8b6ea7de618"
                "viewpoint" "VP06"
            }
        }

        deployment * icapTest "deploy-icap-test" "Feat-1, VP06 and VP05: the ICAP test stack of the live tests." {
            include *
            autoLayout tb
            properties {
                "stakeholders" "Developers; testers"
                "decisions" "8dcb4b20-ea4b-4404-b265-b8b6ea7de618"
                "viewpoint" "VP06,VP05"
            }
        }

        deployment televerse development "deploy-dev" "VP06 and VP05: local run with the dev profile." {
            include *
            autoLayout tb
            properties {
                "stakeholders" "Developers"
                "viewpoint" "VP06,VP05"
            }
        }

        container televerse "operations" "VP07 Operational: monitoring, probes and alerting." {
            include operator prometheus kubernetes backend
            exclude "relationship.tag!=Telemetry"
            autoLayout tb
            properties {
                "stakeholders" "Platform operations; support; service owners"
                "decisions" "6d809cf0-6092-4fc9-b836-93ee2eaccb55,c105602f-0eb8-410a-a1a8-e99ad37b000b"
                "viewpoint" "VP07"
            }
        }

        styles {
            element "Person" {
                shape Person
                background #08427B
                color #ffffff
            }
            element "Software System" {
                background #1168BD
                color #ffffff
            }
            element "Container" {
                background #438DD5
                color #ffffff
            }
            element "Component" {
                background #85BBF0
                color #000000
            }
            element "External" {
                background #999999
                color #ffffff
            }
            element "Database" {
                shape Cylinder
            }
            element "Web Browser" {
                shape WebBrowser
            }
            element "Feat-1" {
                stroke #C0392B
                strokeWidth 4
            }
            element "Information" {
                shape Folder
                background #F5E6C8
                color #000000
            }
            element "Sync" {
                shape Ellipse
                background #FFF2CC
                color #000000
            }
            element "Task" {
                shape Hexagon
                background #D5E8D4
                color #000000
            }
            relationship "Relationship" {
                routing Orthogonal
            }
            relationship "Telemetry" {
                dashed true
                color #707070
            }
            relationship "Feat-1" {
                color #C0392B
            }
        }
    }

    configuration {
        scope softwaresystem
    }
}
