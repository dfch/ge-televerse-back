## 12. Code level (C4 Level 4)

C4 draws the code level as UML class diagrams, and only for the components where it helps. Structurizr has no class element, so the class diagrams are PlantUML files in `code/`, written from the source of branch `feat-1-icap-antivirus`. A component that has one names it in its property `code.diagram`.

### Antivirus policy and scanner abstraction (FEAT feat-1)

Components: AntivirusService, ClamdScanner, IcapScanner. Source: `code/code-antivirus-policy.puml`.

`AntivirusService` keeps the policy common to both engines: fail-mode, scan timeout, meters and the availability gauge. The protocol sits behind the interface `MalwareScanner`. `AntivirusConfiguration` creates the one scanner that `app.antivirus.engine` selects, and an unknown value stops the start.

![Antivirus policy and scanner abstraction](img/code-antivirus-policy.png)

### The ICAP client (FEAT feat-1)

Components: IcapScanner, ICAP codec and vendor profile. Source: `code/code-icap-client.puml`.

`IcapScanner` opens a new connection for each request, keeps the last `OPTIONS` answer, and holds the canary state. `IcapRequestEncoder` and `IcapResponseParser` are the codec. `IcapVerdicts` decides the verdict with the vendor profile. `IcapText` cleans every value that comes from the server before it reaches a log line or an exception.

![The ICAP client](img/code-icap-client.png)

### The session domain model

Components: SessionService, Originator lock and rate limiter. Source: `code/code-session-model.puml`.

The records are stored as JSON (`HazelcastJsonValue`), not as serialized objects, so the Hazelcast members need no application class.

![The session domain model](img/code-session-model.png)
