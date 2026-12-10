## 2. Tailored matrix

The defaults are the weights of TXT d08f245d section 4 (96 cells: 37 primary, 33 secondary, 26 not required). This section records every change of a default and the perspectives set aside for the whole architecture. Each view section (5 to 11) answers its remaining cells in a table, with the status Answered, Partly (some points answered, the gap named) or Missing input (M-nn).

### 2.1 Perspectives set aside for the whole architecture

| Perspective | Decision | Reason |
|-------------|----------|--------|
| SA Safety | Set aside | Not safety relevant (section 1.1): no physical process, no energy, no protected party at risk |
| IC Interaction Capability | Applies, reduced | The backend has no user interface of its own; the person-facing interfaces are in the web component and the SPA of a separate repository. The cells are answered for the API consumers and the operators |
| LO Location | Applies | All elements run in the State's data centre, but users reach the system from anywhere over the internet |
| RG Regulation | Applies | Personal data of citizens is processed (documents, IP addresses) |
| RS Resources | Applies | Always applies |

### 2.2 Changes of default weights

| Cell | Default | Tailored | Reason |
|------|---------|----------|--------|
| VP04 x SA | Primary | Not required | Safety set aside |
| VP02 x SA | Primary | Not required | Safety set aside |
| VP06 x SA | Primary | Not required | Safety set aside |
| VP01, VP03, VP05, VP07 x SA | Secondary | Not required | Safety set aside |
| VP02 x IC | Primary | Partly in scope | The backend's interfaces for persons are the SPA's (separate repository); answered for error messages and the API |
| VP04 x SE | Not required | Secondary | Shared mutable state that decides on security (the ICAP canary state) lives in a concurrency structure; one check added: how that state is protected against races |
| VP06 x RS | Not required | Secondary | The cost of the shared antivirus service drove a deployment decision (shared service instead of sidecar); one check added: which deployment choices follow from cost |

### 2.3 Default for the system class

For an enterprise application the TXT expects the Information view in full for Maintainability and Regulation; both cells are primary and answered in section 7. Because the system runs as several pods without session affinity, every Reliability cell of the Concurrency and Deployment views is kept primary.
