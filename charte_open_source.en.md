<!-- source: charte_open_source.md@b9d4b9f -->
# Open source charter

[Français](charte_open_source.md) | **English**

> **Unofficial translation.** This is an unofficial English translation of the open source charter of the State of Geneva. The authoritative text is the French charter in [republique-et-canton-de-geneve/strategie-open-source](https://github.com/republique-et-canton-de-geneve/strategie-open-source/blob/main/charte_open_source.md).

> **Provenance.** Copy of the open source charter of the Republic and Canton of Geneva,
> taken from the reference repository
> [republique-et-canton-de-geneve/strategie-open-source](https://github.com/republique-et-canton-de-geneve/strategie-open-source/blob/main/charte_open_source.md).
> The reference repository is authoritative; this copy is included here so that the
> commitments made by the GE-Televerse team can be read directly from the
> sources. In case of divergence, refer to the upstream version.

This document lists the points that teams commit to checking before they
publish their code as open source on
[the GitHub page of the State](https://github.com/republique-et-canton-de-geneve).

## Overview

This charter is divided into 8 domains.
A code "publication officer" commits to complying with this charter
and to making the other team members who contribute
to the publication of the code comply with it.
The "publication officer" is a member of the project team who takes care
of the publication process on GitHub;
this role can be held by one or more people, usually one
or more developers.

## The charter

**1. Target audience**

As the [GitHub page of the State](https://github.com/republique-et-canton-de-geneve) is
the one of the administration of the canton of Geneva,
it is intended to host the publications of employees of
the whole "petit État" (the core cantonal administration), and therefore not only of the OCSIN.
It is, however, managed by the OCSIN.

**2. Authorization to publish**

As the OCSIN management wants to promote the publication of code as open source,
it has endorsed an
[open source strategy](https://github.com/republique-et-canton-de-geneve/strategie-open-source).
Publication is therefore officially recommended.
However:
- For the publication of business source code, publication requires a double
  approval: that of the business and that of the publication officer's line management.
- For the publication of technical source code, publication requires only the
  approval of the publication officer's line management.

Each manager supports their team and sets the conditions for checking the
items of the charter.

**3. Confidentiality**

As exposing the sources on GitHub must not give attack information
to malicious people,
the team makes sure that it has removed
all secrets, both in the sources _and in the history of the sources_.

- "Secret" means any sensitive information, not only
  passwords: user names, machine names, URLs internal to the State,
  in particular.
  The recommended procedure is to scan the GitLab repositories, as a preventive measure.
- To remove secrets that are already in the history of the sources, contact
  the Development Resources team (see below).

**4. Security**

As the published sources must not contain security flaws that
a malicious person could use to attack the application
in production at the State,
the team makes sure that a vulnerability scan of the dependencies as well
as an analysis that detects security flaws in the code have been run
with the tools available at the OCSIN,
and that their results have then been analyzed.

- The team carries out these actions not only before publication, but also
  afterwards.
  If the code is stored only on GitHub (and not on the internal GitLab), then
  the team should carry out an analysis with one of the tools available at the OCSIN.
- The team commits to removing from the list of maintainers of the GitHub project
  the members who have left the project or the OCSIN.

**5. License**

As not stating a license on published code creates legal
uncertainty about it, the team makes sure that the published sources include a
license file.

- For a Git project that contains mainly code, the team
  will preferably choose the permissive license
  [Apache 2.0](https://spdx.org/licenses/Apache-2.0.html),
  chosen by the State as the default license,
  or one of the copyleft licenses
  [AGPL 3](https://spdx.org/licenses/AGPL-3.0-only.html)
  and
  [EUPL](https://spdx.org/licenses/EUPL-1.2.html).
- For a Git project that contains mainly documentation, the team
  will preferably choose the permissive license
  [Creative Commons BY](https://spdx.org/licenses/CC-BY-2.5.html),
  chosen by the State as the default license,
  or the copyleft license
  [Creative Commons BY-SA](https://spdx.org/licenses/CC-BY-SA-2.0.html).
- If the team thinks it has good reasons to choose another license, it is
  asked to contact the open source committee of the State.

**6. Isolation**

As an external user who clones a GitHub repository must be able to
build the software and run it,
the team makes sure that the code has no coupling to components specific
to the organization.
- Dependencies on libraries that are not open source must be avoided
- If the code has couplings to components specific to the organization,
  make sure that these couplings are stubbed, both in
  the dependencies and in the code itself.
- If it is clear that the external user will not be able to
  build the software, this limitation should be highlighted
  in the documentation of the software, for example by warning that the code
  is published only for transparency and not for sharing.

**7. Quality**

As the code exposed on GitHub contributes to the reputation of the State,
the team makes sure that this code is of good quality.
- Unit tests must be present, in particular.
- The code is submitted to analysis by quality tools, such as SonarQube,
  the detected flaws have been removed and the unit test coverage
  rate is satisfactory.
- Once the code is published on GitHub, it must be submitted to a quality
  analysis by a tool available from outside the OCSIN, such as
  SonarCloud, through an Action in GitHub
- This code quality in turn serves the quality of the application in production
  internally.
- An example analysis configuration is provided by the
  [gitSync](https://github.com/republique-et-canton-de-geneve/git-sync/blob/master/.github/workflows/maven.yml) project.

**8. Documentation**

As the code exposed on GitHub contributes to the reputation of the State,
the team makes sure that it is properly commented.
- A comprehensive README file is included in the sources.
  This file must include: the purpose of the software, if possible its business rules,
  the technical means to build it and the means to run it.
- The code itself is commented, with particular attention to the interfaces.


**9. Follow-up**

As respect is one of the values of the open source world,
the team commits to handling any feedback from the community:
questions, proposals, pull requests, etc.
- You must be willing to spend time on this feedback, even when the EdG development project has ended.
- You must watch out for hostile pull requests, which aim for example to
  introduce security flaws.

## Remarks

For any request for information or support, the best way is to create,
for the attention of the Development Resources team (OCSIN-DSOL),
a ticket in the Jira project OPENSRC.
