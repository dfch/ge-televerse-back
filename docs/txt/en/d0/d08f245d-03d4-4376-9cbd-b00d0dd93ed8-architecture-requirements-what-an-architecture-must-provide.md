---
classification: null
created: '2026-12-09T13:06:59.493+01:00'
id: d08f245d-03d4-4376-9cbd-b00d0dd93ed8
status: draft
type: txt
updated: '2026-12-09T13:06:59.493+01:00'
version: 1.0.0
---

# Architecture Requirements: What an Architecture Must Provide

This document states what the architecture of a software-intensive system must provide, how such an architecture is created, and how it is reviewed. It is written for the architect, a person or an agent, who produces the architecture. It is generic: it applies to any system, and it names no modelling tool and no notation.

The word "must" states a requirement on the architecture. A review checks an architecture against these requirements. "Can" states an option.

## 1. Scope and Status

An architecture, in this document, is the architecture description of one system: a set of views, the decisions behind them, and the items that concern the system as a whole. The document covers four subjects that together define its content, and two procedures:

- the viewpoints, which say what an architecture must show (section 3);
- the perspectives, which say which qualities and constraints each view must address (section 4);
- the assessment dimensions, which say what makes the answer of an architecture good (section 5);
- the architecture principles, which guide the decisions (section 6);
- how an architecture is created from these four subjects (section 7);
- how an architecture is reviewed against them (section 8).

Status. This document is self-contained: it repeats the lists that two other documents define, so that it can be read alone. The definitions are in the Architecture Model (TXT 30983f27-f5aa-4d42-972e-5593f0c3ba09, Draft 0.14) and in the Architecture Review Checklist (TXT 23ded6d8-b184-4ef5-9fd9-9e484a1da7f9, Draft 0.21). The lists here are a copy of 2026-12-09. Where this document and the two definitions differ, the definitions are right and this document must be corrected. All three documents are drafts.

The viewpoints follow Rozanski and Woods, Software Systems Architecture, 2nd edition (R+W). The first nine perspectives are the product quality characteristics of ISO/IEC 25010:2023. The terms architecture description, viewpoint and view follow ISO/IEC/IEEE 42010.

## 2. Terms

- Stakeholder and concern: a stakeholder is a party with an interest in the system. A concern is an interest that matters to a stakeholder.
- Viewpoint: a template for a view. It names the concerns that the view answers and the kinds of model that the view contains. A viewpoint is generic and the same for every system.
- View: the description of one system from one viewpoint. A view conforms to exactly one viewpoint.
- Perspective: a quality or a constraint that is judged across the views, for example Reliability or Regulation. A perspective usually changes views. It does not create a new view.
- Matrix cell: the crossing of one viewpoint and one perspective. A cell is primary, secondary or not required by default (section 4.2).
- Assessment dimension: a kind of merit of the answer that an architecture gives, for example complete, correct or verifiable.
- Principle: a statement of belief, approach or intent that guides the architecture. It has a rationale and implications.
- Decision: a choice with significance for the architecture, with its rationale.
- Element: a part of the system that a model names, for example a person, an external system, a runtime element, a module, a data entity or a node.

## 3. Viewpoints: What an Architecture Must Show

An architecture must contain one view for each of the seven viewpoints below, and the system-level items of section 3.8. A view can be short. A view can be left out only with a written reason, for example a system with one process and no concurrency of its own.

Each view must name the stakeholders it is written for, must answer the concerns of its viewpoint, and must contain the kinds of model that make the answers visible. The concerns are those of R+W.

### 3.1 VP01 Context

The Context view shows the system in its environment. It must state the scope and the responsibilities of the system, the external entities (persons, organisations and systems) with the services and the data they use or provide, the external interfaces with their nature and characteristics, other dependencies on the environment, and the impact of the system on its environment. It must be complete, consistent and coherent as a whole.

Typical models are a context model with the actors and an interface list, and interaction scenarios. The view is written for all stakeholders, especially acquirers, users and developers.

Rule for interfaces: the external side of an interface (who the partner is, what the interface is for, what is agreed) belongs to this view. The connectors and the handling inside the system belong to the Functional view.

### 3.2 VP02 Functional

The Functional view shows the runtime elements of the system. It must state the functional capabilities, the external interfaces as the system handles them, the internal structure (elements, their responsibilities, their interfaces and their interactions), and the functional design philosophy.

Typical models are a functional structure model with an interface catalogue and interaction sequences. The view is written for all stakeholders, architects and developers.

### 3.3 VP03 Information

The Information view shows the data of the system. It must state the structure and the content of the information, its purpose and usage, its ownership, the information that the enterprise owns and the system uses, identifiers and their mappings, how stable the meaning of the information is, the storage models, the flow of information, its consistency, its quality, its timeliness and age, and archiving and retention.

Typical models are a data model, a data flow model and an ownership matrix. The view is written for data architects, developers and compliance.

### 3.4 VP04 Concurrency

The Concurrency view shows what runs at the same time. It must state the task structure, the mapping of functional elements to tasks, the communication between processes, the management of state, synchronization and integrity, the support for scalability, startup and shutdown, the handling of a failed task, and reentrancy.

Typical models are a process model, a state model and sequence models. The view is written for developers, testers and some administrators.

### 3.5 VP05 Development

The Development view shows what the developers need. It must state the module organization, the common processing, the standardization of design, the standardization of testing, the instrumentation, and the organization of the codeline.

Typical models are a module structure model, a common design model, a codeline model and a description of build and pipeline. The view is written for developers, testers and release engineers.

Rule: the Functional view describes runtime elements, the Development view describes source modules. Where the runtime calls are the source calls (one process, direct function calls), the Development view holds the structure and the Functional view only refers to it.

### 3.6 VP06 Deployment

The Deployment view shows where the system runs. It must state the runtime platform, the specification and the quantity of hardware or hosting, the requirements of third-party software, the compatibility of the technologies, the network requirements, the network capacity, and the physical constraints.

Typical models are a runtime platform model, a network model and a technology dependency model. The view is written for system administrators, infrastructure engineers and operations.

### 3.7 VP07 Operational

The Operational view shows how the system is run. It must state installation and upgrade, functional migration, data migration, operational monitoring and control, alerting, configuration management, performance monitoring, support, backup and restore, and operation in third-party environments.

Typical models are installation, migration, configuration management, administration and support models, with runbooks and a monitoring design. The view is written for system administrators, production engineers, support and service owners.

Rule: the Deployment view describes the environment. The Operational view describes how the system is run in it.

### 3.8 SY System: the items no single view can hold

Some content concerns the system as a whole. It is not a view and has no viewpoint. An architecture must provide these items, each once:

- a security target (the assets, the security objectives, the protected parties, the assumptions) and a threat model;
- if the system is safety relevant, a hazard analysis and a safety concept;
- a register of the laws, regulations and policies that apply;
- a register of the constraints of time, budget, staff, skills and external dependencies;
- the decisions, with their rationale, and the adopted principles (section 6).

They are written for security officers, safety engineers, compliance, sponsors and architects.

## 4. Perspectives: What Each View Must Address

### 4.1 The twelve perspectives

A view that only shows structure is not enough. Each view must also show how the system reaches its qualities and stays within its constraints. The twelve perspectives name them.

| Code | Perspective | What it judges |
|------|-------------|----------------|
| FS | Functional Suitability | The functions are complete, correct and appropriate for the tasks of the users |
| PE | Performance Efficiency | Response time and throughput, use of resources, capacity |
| CO | Compatibility | Exchange of information with other systems, and operation next to other software |
| IC | Interaction Capability | How the users, the operators and the maintainers interact with the system |
| RE | Reliability | Operation without fault, availability, tolerance of faults, recovery |
| SE | Security | Confidentiality, integrity, accountability, authenticity, resistance to attack |
| MA | Maintainability | Modularity, analysability, modifiability, testability |
| FL | Flexibility | Adaptation to other environments, scalability, installation |
| SA | Safety | No state in which life, health, property or the environment is endangered |
| RG | Regulation | Laws, industry regulation, privacy, retention, organisational policy and adopted principles |
| LO | Location | Distance between elements, sites, links, time zones |
| RS | Resources | Time, cost, staff, skills and external dependencies, for build and for operation |

The first nine are the ISO/IEC 25010:2023 characteristics. Regulation, Location and Resources come from R+W. They are constraints on the system and its environment, which the ISO model does not express. Scalability is part of Flexibility, as in ISO. R+W group it with performance, so the two are read together.

Topics without a perspective of their own are placed as follows: privacy under Security (protection of personal data) and Regulation (data protection law); energy use under Performance Efficiency; cost under Resources; lock-in under Flexibility; observability in the Operational view, with the instrumentation in the Development view.

### 4.2 The weight of a cell

Not every perspective matters equally in every view. Three weights are used:

- Primary: the view must address the perspective in full. The view is the place where this quality is designed for the concerns of its viewpoint.
- Secondary: the view must answer one stated cross-check. The main treatment is in another view.
- Not required: the view need not address the perspective, unless the scope of the system makes it relevant.

Rule behind the weights: a cell has a weight only when it holds a question that no other cell holds. Of the 96 cells, 37 are primary, 33 are secondary and 26 are not required.

Some perspectives can be set aside once for the whole architecture, each with a one-line reason: Interaction Capability when the system has no interface for a person, Location when all elements and all interacting systems are in one place, Regulation when no law, regulation or policy applies. Resources always applies. Safety is decided explicitly (section 7.1): the architecture must state "safety relevant" or "not safety relevant" with a reason, and the Safety perspective applies only in the first case.

### 4.3 VP01 Context

| Perspective | Weight | The view must show |
|-------------|--------|--------------------|
| FS | Primary | Which functions belong to the system and which to external systems. The responsibilities between the system and each external entity. The impact of the system on its environment |
| CO | Primary | A catalogue of the external interfaces: partner, direction, protocol, data, owner. Who may change an interface and how it is versioned. That both sides read the exchanged data in the same way |
| SE | Primary | Which external entities are trusted, and with what. How each external connection is authenticated, authorised and protected. Which interfaces can be reached from where. Which classes of data cross the boundary |
| PE | Secondary | The load, the volume and the response time agreed for each external interface, in both directions |
| IC | Secondary | Every user group at the boundary, including operators and non-human users |
| RE | Secondary | The availability that each external system offers, and the availability that the system assumes |
| FL | Secondary | Which external systems or interfaces are expected to change, and how the system is shielded from that |
| SA | Secondary | Which external systems and persons take part in a hazard or in a safety function, and what happens when one sends wrong data |
| LO | Secondary | Where the external systems and the users are, and the characteristics of the links to them |

Not required: MA, RG, RS.

### 4.4 VP02 Functional

| Perspective | Weight | The view must show |
|-------------|--------|--------------------|
| FS | Primary | The element that realises each functional requirement or use case. That no element is without a requirement. That the responsibilities are stated and do not overlap |
| CO | Primary | Each connector between elements: style, protocol, data. The versioning of internal and extension interfaces. How external interfaces are handled inside |
| IC | Primary | Which elements offer a user interface, and to which user group. Consistency across the interfaces. Protection against user error and help for the user. Accessibility |
| SE | Primary | Where access is decided and enforced. How input is handled at each entry. How a tenant is resolved, and which privileges extension code has, where these exist. Audit logging |
| MA | Primary | Coupling and cohesion of the runtime elements. Dependency cycles. The size and the responsibilities of each element |
| FL | Primary | The changes that are expected, and the extension or variation point that absorbs each. Which elements bind the system to one product. What is changed by configuration |
| SA | Primary | The inner design of each safety function: how it senses, decides and acts, its diagnostics, and its behaviour when it fails itself |
| PE | Secondary | The elements on the critical path of each performance scenario, and the share of the time budget of each |
| RE | Secondary | The functions that continue in a degraded mode when an element fails |

Not required: RG, LO, RS.

### 4.5 VP03 Information

| Perspective | Weight | The view must show |
|-------------|--------|--------------------|
| CO | Primary | The data shared with other systems and the system that is its master. The mapping of identifiers between systems. The exchange formats and their versions |
| RE | Primary | The consistency that each class of data needs, and how it is reached. The recovery point of each class |
| SE | Primary | The classification of the information. The access rules for each class. The protection of stored data. The separation of tenant data, where tenants exist |
| MA | Primary | Which element writes each entity. How a schema change is made and what it affects. Which elements are coupled through shared stored data |
| RG | Primary | The personal and regulated data. The retention period and the deletion of each class. The place of storage that the law requires |
| FS | Secondary | The entity that holds each information requirement |
| PE | Secondary | The expected data volumes and growth, and how the access paths handle them |
| IC | Secondary | How timeliness, accuracy and consistency of the information that users see are ensured |
| FL | Secondary | How the data model scales beyond the expected volume |
| SA | Secondary | The data that is safety relevant (limits, calibration, configuration), and how its integrity is protected |
| LO | Secondary | Where data is stored and replicated, and the delay and the consistency between sites |

Not required: RS.

### 4.6 VP04 Concurrency

| Perspective | Weight | The view must show |
|-------------|--------|--------------------|
| PE | Primary | The task structure and the mapping of elements to tasks. Contention: shared resources, locks, pools, queue limits. The cost of the communication between processes |
| RE | Primary | What happens when a task fails. The order of startup and shutdown. How shared state is protected, and how deadlock and starvation are avoided. Delivery guarantees, duplicates and compensation. Which shared resource one caller can exhaust, and how that is limited |
| SA | Primary | The reaction time of each safety function. Priority and scheduling of safety tasks. The watchdog. The separation of safety tasks from other tasks at run time |
| FS | Secondary | The functions that must give the same result under concurrent execution, and how that is ensured |
| MA | Secondary | How concurrency defects are found: analysis, tests, tools |
| FL | Secondary | The shared state or the locks that limit scaling out |
| LO | Secondary | How delay, clock differences and link loss between sites affect coordination |

Not required: CO, IC, SE, RG, RS.

### 4.7 VP05 Development

| Perspective | Weight | The view must show |
|-------------|--------|--------------------|
| SE | Primary | The secure coding rules. The scanning of dependencies and the list of components. How secrets are kept out of code and pipeline. The integrity of the build pipeline. The security tests in the build |
| MA | Primary | The module structure and the dependency rules. The test strategy. The common design rules and the common processing. The instrumentation |
| RS | Primary | How the modules fit the teams, including teams at several sites. The capacity and the cost of the build and test environments. Make or buy for each module |
| PE | Secondary | The performance rules and the performance tests that bind the developers |
| CO | Secondary | How compatibility of libraries, versions and interface standards is kept in the build |
| IC | Secondary | How long a new developer needs to build, run and test the system locally, and what supports that |
| RE | Secondary | The common rules for error handling, timeouts and retries |
| FL | Secondary | How variants and target platforms are handled in the codeline and the build |
| SA | Secondary | The development standard and the tool qualification for safety-relevant software |
| LO | Secondary | Where the codeline, the build and the test environments are, and the delay or the access limits for each development site |

Not required: FS, RG.

### 4.8 VP06 Deployment

| Perspective | Weight | The view must show |
|-------------|--------|--------------------|
| PE | Primary | The sizing of hardware or hosting against the load. The network capacity. Limits and headroom. How capacity is shared between tenants, where tenants exist |
| CO | Primary | The compatibility of platform, third-party software and system, by version. Operation next to other software on the same platform. What the third-party software requires |
| RE | Primary | The availability and recovery targets. The nodes and services without a redundant counterpart, and the effect of each on the target. The failure domains. Detection of failure, and failover or safe state. Recovery of state and data. Behaviour when an external system is unavailable. The failure tests |
| SE | Primary | Network zones, trust boundaries and their crossings. Hardening of nodes and platform. Keys and secrets on the platform. Exposure of management interfaces |
| FL | Primary | Which elements scale by instances, to which limit, automatically or by hand. What binds the system to this platform, and how it can move to another |
| SA | Primary | Placement and physical separation of the elements of each safety function. The state of the platform after loss of power or network. Physical and environmental limits |
| LO | Primary | The site or region of each node. The links between sites: delay, capacity, failure. Distance and independence of the disaster recovery site |
| MA | Secondary | That an environment can be rebuilt and changed from its description |
| RG | Secondary | The third parties that host or operate each node, their jurisdiction, and the obligations that cover each of them |

Not required: FS, IC, RS.

### 4.9 VP07 Operational

| Perspective | Weight | The view must show |
|-------------|--------|--------------------|
| RE | Primary | Monitoring and alerting for failures. Backup and restore, with restore tests. Incident handling and recovery analysis. Operational control: start, stop, switch over |
| SE | Primary | Privileged access of operators. Patch and vulnerability management. Rotation of keys and secrets. Security monitoring and incident response. Protection of backups |
| MA | Primary | Configuration management. Diagnosis in operation. The support model and its escalation |
| FL | Primary | Installation and upgrade: the number of steps, the manual steps, the duration, the rollback. Functional and data migration. Operation in third-party environments |
| RS | Primary | Operating staff, skills and support hours. Who operates the system, and under which agreement. The operating effort against what is funded |
| PE | Secondary | The performance measures that are monitored, their targets, and the use of the trend for capacity planning |
| CO | Secondary | The fit to the operations tooling of the organisation, and the parallel run of old and new system during migration |
| IC | Secondary | The usability of the operator and administration interfaces |
| SA | Secondary | The procedures for maintenance, for the bypass of a safety function and for periodic proof tests |
| RG | Secondary | The operational obligations: retention, reporting duties, records |
| LO | Secondary | Operation and support across time zones and remote sites |

Not required: FS.

### 4.10 SY System

The system-level items of section 3.8 are addressed under four perspectives, all primary. Each starts with its target: without a stated target, obligation or constraint, a perspective cannot be judged in any view.

| Perspective | The architecture must show |
|-------------|----------------------------|
| SE | The security target. The threat model of the whole system. For each threat the control, the element that implements it, and the evidence. Who accepted the residual risks, and where. How and how often the controls are verified |
| SA | The hazard analysis, with the party that each hazard affects. The safety target or integrity level for each hazard. The safety function and the safe state for each hazard. The elements that implement each safety function, end to end. The independence of each safety function from the function it protects against. The verification of each safety function. The conflicts between reliability and the safe state, each with its resolution |
| RG | The register of obligations, and which the system meets itself and which it enables for its operator. For each obligation the requirement, the element and the evidence. The differences between the countries of use |
| RS | The register of constraints and their owners. The fit of the architecture to the team that builds it. The cost of operation and of change over the lifetime. The suppliers, licences and external components the system is bound to, and the plan if one goes away. The owner of each element |

## 5. Assessment Dimensions: What Makes the Answer Good

A perspective says which quality a part of the architecture is about. An assessment dimension says what is judged about the answer. The two are independent: under Reliability in the Deployment view, one question asks where the availability target is stated (verifiable), another which nodes have no redundant counterpart (risk).

An architecture must meet the ten dimensions below. The first group is about the solution, the second about the description.

| ID | Dimension | The architecture must |
|----|-----------|-----------------------|
| AD01 | Completeness | Address all relevant stakeholder concerns and requirements |
| AD03 | Correctness | Address the requirements and the constraints correctly |
| AD04 | Feasibility | Be possible to build and to run within the technical, organisational and financial constraints |
| AD05 | Appropriateness | Be appropriate for the context and the complexity of the system, as a whole |
| AD12 | Risk management | Identify its risks and treat them |
| AD13 | Necessity | Contain no significant element or decision without a stakeholder need or a constraint behind it |
| AD02 | Consistency | Have elements, decisions and views that agree with each other |
| AD06 | Traceability | Let each decision be traced to a requirement, a concern or a constraint |
| AD07 | Verifiability | State its properties and claims so that they can be verified objectively |
| AD09 | Understandability | Be understandable to the stakeholders each view is written for |

The IDs AD08, AD10, AD11, AD14 and AD15 are deprecated and never reused. They named topics that the perspectives Maintainability, Flexibility, Regulation and Resources carry.

Six dimensions also apply to the description as a whole, once:

- Completeness: stakeholders, concerns and viewpoints are identified, and every concern is covered by at least one view.
- Consistency: the correspondences between views are recorded, and names and elements agree across views.
- Traceability: each significant decision links to a requirement, a concern or a constraint, and its rationale is recorded.
- Verifiability: each quality claim names how it will be checked.
- Understandability: a stakeholder from each audience can find and read the views meant for them.
- Necessity: an element or a decision without a need behind it is named, with the reason why it remains.

## 6. Architecture Principles

### 6.1 The library

The principles below are a library of well-known principles. Nobody has decided that a system applies them. An architecture must state which of them it adopts (section 6.2). An organisation can add principles of its own to its copy of the library, each with its own ID.

| ID | Principle |
|----|-----------|
| PR01 | Separation of concerns, single responsibility, high cohesion |
| PR02 | Loose coupling, minimise dependencies |
| PR03 | Encapsulation, information hiding |
| PR04 | Explicit interfaces |
| PR05 | Design for change. Counterweight: PR15 |
| PR06 | Defence in depth |
| PR07 | Fail-safe defaults |
| PR08 | Least privilege |
| PR09 | Dependency rule: source dependencies point inward, towards policy |
| PR10 | Acyclic dependencies between deployable units |
| PR11 | Stable dependencies and stable abstractions |
| PR12 | Policy separated from detail; independence of frameworks, user interface and database |
| PR13 | Economy of mechanism, complete mediation |
| PR14 | Stability patterns: timeouts, circuit breaker, bulkhead, idempotency, graceful degradation |
| PR15 | Simplicity, no speculative generality. Counterweight to PR05 |
| PR16 | Observability |
| PR17 | Single source of truth, explicit data ownership |

PR18 is deprecated and never reused. Sources: PR07, PR08 and PR13 follow Saltzer and Schroeder; PR09 to PR12 follow Martin, Clean Architecture; PR14 follows Release It!. PR09 to PR12 are stated for source code and deployable units, so they are shown in the Development view, and a structure model of runtime elements alone is no evidence for them.

State of the library: an entry is a name and a source. A statement, a rationale and implications for each entry are not yet written. PR14 is a group of tactics under one ID. Patterns and tactics will get IDs of their own. Until then, a decision that adopts a principle carries the full statement itself.

### 6.2 What an architecture must do with principles

- Adopt explicitly. Each principle that the architecture follows is adopted by one decision. The decision states the principle, the rationale (why this system adopts it), the implications, and a test that shows whether the principle is followed. It names the entry of the library.
- State the scope. An adopted principle is general (it applies to the whole architecture) or specific to one view.
- Show the application. The architecture names the general principles once, for the whole, and the view-specific principles in the view. A reader can find for each principle where it is applied.
- Follow them. Decisions follow the adopted principles. A decision that departs from an adopted principle says so and gives the reason.
- Record conflicts. Two principles can pull in different directions, for example PR05 and PR15. The architecture records the conflict as a trade-off, with its resolution.

Compliance with the adopted principles is judged under the Regulation perspective, together with organisational policy.

## 7. How an Architecture Is Created

The steps below build an architecture from the four subjects. They are given in order, but the work is iterative: a later step often changes an earlier result.

### 7.1 State the scope and the preconditions

The architect records, before any view:

- the name, the version and the date of what is described, and for a product with variants the variant;
- the system class: local tool, enterprise application, distributed platform, cyber-physical system, or another named class;
- the subject: a product, or one installation of it;
- the intended operating profile: production, production-lite, demonstration or prototype;
- whether one installation serves several tenants, and whether third-party code runs inside the system;
- whether the system is safety relevant, with a one-line reason that names the protected party: people, equipment or the environment. A system that emits or controls energy that can harm people is safety relevant;
- the stakeholders and their concerns;
- the constraints and the assumptions: technical, organisational, financial, regulatory;
- the quality targets in measurable form, for example as scenarios.

A quality without a target cannot be designed for and cannot be judged. The targets are therefore part of the input, not a result of the views.

### 7.2 Tailor the matrix

The architect decides which perspectives and cells apply (section 4.2). The system class gives a default: a local tool needs little of Reliability in the Deployment and Operational views and usually no Location; an enterprise application needs the Information view in full for Maintainability and Regulation; a distributed platform needs every Reliability cell; a cyber-physical system needs the Deployment view and an explicit decision on Safety. Leaving out a primary cell needs a one-line reason. Leaving out a secondary cell needs none. A cell that is not required can be added when the scope calls for it.

### 7.3 Adopt the principles

The architect selects the principles that apply and records each as a decision (section 6.2). This comes before the views, because principles guide the decisions made in them.

### 7.4 Write the system-level items

The architect writes the security target and the threat model, the regulation register and the constraint register, and for a safety-relevant system the hazard analysis (section 3.8 and 4.10). These items set the targets that the views must meet.

### 7.5 Build one model and derive the views from it

Each element and each relationship is described once, in one model, with a name, a responsibility and, where it applies, a technology. A view shows a part of that model for one viewpoint. An element is not described again in a second view. This keeps the views consistent with each other and makes consistency checkable.

A useful order is Context, Functional, Information, Concurrency, Development, Deployment, Operational: each view uses the results of the ones before. A view should stay readable; about 20 elements is a practical limit for one diagram, and a larger view is split.

Each element and relationship carries its origin: extracted from the existing system, inferred by the architect, or proposed. A reader must be able to tell a fact from a proposal.

### 7.6 Apply the perspectives to each view

For each view, the architect goes through the cells of section 4 that apply. In a primary cell, the view must answer all points of the cell. In a secondary cell, it must answer the one check. The answer is part of the view: a model that shows it, or text next to the model.

A model cannot show everything. What a structure model does not carry, for example the data of the Information view, concurrency inside a process, or operational procedures, is written as text or given as a separate model, and the view says where it is.

### 7.7 Record the decisions

Each choice with significance for the architecture is recorded as a decision with its rationale, the options considered, and its link to a requirement, a concern or a constraint. A decision names the principles it follows and the patterns and tactics it applies. Where two qualities conflict, the trade-off and its resolution are recorded. In a conflict between Reliability (keep running) and Safety (stop in the safe state), Safety wins, unless a recorded decision says otherwise.

### 7.8 Check the description as a whole

Before the architecture is given to a review, the architect checks it against section 5: every concern is covered by a view; names and elements agree across views; each decision can be traced; each quality claim names how it will be checked; each audience can read its views; nothing is there without a need. The architect then fixes the baseline: name, version, date.

## 8. How an Architecture Is Reviewed

A review judges an architecture against this document. It uses criteria: one question each, placed in one matrix cell, with the evidence that answers it. The points of section 4 are the questions; where the Architecture Review Checklist holds a written criterion for a point, the review uses that criterion and its ID.

### 8.1 Before the review

A review needs the inputs of section 7.1, and in addition:

- the review type: concept, pre-implementation, pre-release, or periodic health check;
- the requester, the objectives, and who accepts the result;
- the review team, its independence, and the date.

A missing input is itself a finding, against Completeness or Verifiability. The reviewer then tailors the matrix as in section 7.2, and records each change of a default with its reason.

### 8.2 Answer each criterion

For each criterion that applies, the reviewer records three fields, in this order:

| Field | Values |
|-------|--------|
| Applicability | Applicable, or Inapplicable with a one-line reason |
| Evidence | Sufficient, Insufficient (an artefact exists, but it is too weak, too old or not about this baseline), or Missing (nothing exists; a claim that is only asserted counts as missing) |
| Outcome | Satisfactory, Partially or Unsatisfactory. Recorded only when the criterion is applicable and the evidence is sufficient |

The rating follows from the three fields. It is one of five words: Inapplicable, Unassessable (applicable, but the evidence is insufficient or missing), Satisfactory, Partially, Unsatisfactory.

A criterion that asks where something is stated is answered by a search of the baseline. A complete search that finds nothing is sufficient evidence of an unsatisfactory outcome, and the record names the places searched.

### 8.3 Judge the evidence

Evidence has a level, from weakest to strongest:

- Documented: an authored artefact states the fact.
- Demonstrated: a result that someone else can reproduce by running the same check or exercise again.
- Measured: a result that the running system or an automated check produces repeatedly.

The reading of an artefact by a person or by an agent is not evidence. It finds and interprets evidence, and the level is the level of what was read. An agent reaches Demonstrated or Measured only through a recorded check that can be run again, and such a check supports claims about structure, not about quality targets.

Each piece of evidence is recorded with its producer, its name, version and date against the baseline, and the object it is about. Evidence about a copy, a model or a simulation of an element is at most Documented for the element itself. Where two artefacts contradict each other, the executable one (code, configuration) is the evidence, and the contradiction is a finding.

The minimum level that makes evidence sufficient depends on the review type. A concept or pre-implementation review accepts Documented. A pre-release review needs Demonstrated for criteria about how the organisation works. A periodic health check needs Demonstrated for design criteria and Measured for criteria about how the organisation works.

### 8.4 Record findings

A finding is mandatory for the ratings Partially, Unsatisfactory and Unassessable. A finding has an ID, a type (strength, weakness, risk, recommendation, sensitivity point, trade-off point, assumption, open question or non-risk), a severity (critical, major, minor or info), the criterion it belongs to with its viewpoint, perspective and assessment dimension, a description, a recommendation with an owner, and a status. A risk has a likelihood and an impact. A recommendation that is a decision can become a decision document.

### 8.5 Check the description as a whole

The reviewer runs the six checks of section 5 once, over the whole description. The reviewer also checks the adopted principles: that each is recorded as a decision with a test, and that the decisions follow them.

### 8.6 Report and evaluate

The report gives the count per rating word, per perspective and per assessment dimension, and the list of findings. Ratings are ordinal: they are never averaged, and they have no numeric value. This document defines no knock-out criteria and no weights. Which findings are critical depends on the organisation and the system; the final evaluation decides it, with the operating profile as context, and the party named in section 8.1 accepts the result.

## 9. Related Documents

TXT 30983f27-f5aa-4d42-972e-5593f0c3ba09: Architecture Model: Viewpoints, Perspectives and Structurizr Mapping

TXT 23ded6d8-b184-4ef5-9fd9-9e484a1da7f9: Architecture Review Checklist: Viewpoints x Perspectives

QA 25bd5b93-a228-4d6c-8b70-d143dfd39444: Architecture Review Checklist: Decisions and Open Items

## Updates

<!-- Newest entry first -- prepend new entries directly below this comment. -->

### 2026-12-09 12:30:00.000Z - Created

First draft. Self-contained copy of the viewpoints, the matrix weights with one statement per cell, the ten assessment dimensions and the principle library PR01 to PR17, taken from the Architecture Model (Draft 0.14) and the Architecture Review Checklist (Draft 0.21). New text: how an architecture is created (section 7) and a summary of the review procedure (section 8). Tool-neutral and generic. Issue 267.
