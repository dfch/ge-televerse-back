---
classification: null
created: '2026-12-03T14:24:22.242+01:00'
id: feat-2-docs-en
status: planning
type: feat
updated: '2026-12-03T14:50:00.000+01:00'
version: 1.1.0
---

# Feature: English versions of the documentation

## Plan

### Overview

The repository documentation is written in French, as upstream CONTRIBUTING.md requires. This feature adds an English counterpart next to each French document (`README.md` gets `README.en.md`, and so on), so non-French-speaking users and contributors can use the project. French stays the reference version.

GitHub issue: dfch/ge-televerse-back#2. For now, the translations live in the fork only: no upstream issue is opened (decision of 2026-12-03). The plan is written so the fork stays easy to sync with upstream, and so the work can still be proposed upstream later. If it is, CONTRIBUTING.md:108-112 ("documentation in French") is the rule to discuss in that upstream issue, and this FEAT is renamed to the upstream issue number.

### Requirements

- REQ-001: Each Markdown documentation file listed in Scope has an English counterpart in the same directory, named with the `.en.md` suffix before the extension.
- REQ-002: The English text is a complete and faithful translation of the French source at the time of translation; nothing is summarized, left out or corrected. Defects found in the French source are recorded in the defect list (Task 120.140), not fixed in the translation.
- REQ-003: These stay as in the source, in code formatting or not: code identifiers, endpoints, HTTP status codes, error codes, configuration keys, environment variables, metric names, file paths, code blocks, commit-message examples (upstream requires French commits, for example `fix(sécurité): …`), and CHANGELOG section names when they are quoted as instructions to contributors (`Non publié`, `Ajouté`, `Modifié`, `Corrigé`, `Sécurité`).
- REQ-004: Each English file has a text-only language line directly below its H1, for example `Français | **English**`, linking to the French file. French files are not changed (see Design Notes).
- REQ-005: Internal links in an English file point to the English counterpart when one exists, and to the French file otherwise; anchors are updated to the English headings. Links that are already broken in the French source are kept as they are and listed in the defect list.
- REQ-006: `charte_open_source.en.md` starts, below its H1, with a notice that it is an unofficial translation, and that the authoritative text is the French charter in republique-et-canton-de-geneve/strategie-open-source.
- REQ-007: `CHANGELOG.en.md` translates the full history, keeps the version headings, dates and the ` — ` separator, maps the section headings (`Non publié` to `Unreleased`, `Ajouté` to `Added`, `Modifié` to `Changed`, `Corrigé` to `Fixed`, `Sécurité` to `Security`), renames the matching link reference definitions at the end of the file (`[Non publié]:` to `[Unreleased]:`), and links the English pages of Keep a Changelog and SemVer.
- REQ-008: Each English file records, in an HTML comment on its first line, the French source file and the commit it was translated from, for example `<!-- source: README.md@b9d4b9f -->`.
- REQ-009: A drift check lists every English file whose French source changed since the recorded commit (`git log --oneline <sha>..HEAD -- <source>` is not empty), and prints the diff of the source. It runs after each upstream sync.
- REQ-010: The Mermaid diagram of `README.en.md` has its labels translated; the circled flow numbers ①-⑤ stay the same as in the French diagram, and the text that cites them matches.
- REQ-011: `publiccode.yml` is not changed while the translations are fork-only; the English `description` block is part of the upstream proposal (see Design Notes).

### Acceptance Criteria

- [ ] ACC-001: Every Markdown file in Scope has its `.en.md` counterpart with the language line of REQ-004 and the source comment of REQ-008.
- [ ] ACC-002: `lychee --offline --include-fragments` over the English files in Scope reports no broken link or anchor other than those in the defect list.
- [ ] ACC-003: The Mermaid diagram of `README.en.md` renders on GitHub, with the same flow numbers as the French one.
- [ ] ACC-004: A section-by-section comparison of each pair shows the same headings, tables, code blocks, and inline code values (REQ-002, REQ-003).
- [ ] ACC-005: `charte_open_source.en.md` contains the notice of REQ-006.
- [ ] ACC-006: `CHANGELOG.en.md` has the same versions and dates as `CHANGELOG.md`, the section headings of REQ-007, and working `[Unreleased]` and version links.
- [ ] ACC-007: The drift check reports nothing right after translation, and reports `README.en.md` when a test commit changes `README.md`.
- [ ] ACC-008: A sync of upstream `opensource` into the fork after this feature merges without conflict in the French files.
- [ ] ACC-009: The defect list is published as an issue on dfch/ge-televerse-back.

### Scope

#### Included

- `README.md` to `README.en.md`
- `docs/api.md` to `docs/api.en.md`
- `CONTRIBUTING.md` to `CONTRIBUTING.en.md`
- `SECURITY.md` to `SECURITY.en.md`
- `CHANGELOG.md` to `CHANGELOG.en.md`, full history
- `charte_open_source.md` to `charte_open_source.en.md`, marked as unofficial
- `src/test/resources/fixtures/README.md` to `src/test/resources/fixtures/README.en.md`
- The drift-check script and its use after upstream syncs, documented in `AGENTS.md`
- A list of defects found in the French sources

#### Explicitly Out Of Scope

- Changing any French file, including `publiccode.yml`, while the work is fork-only.
- Translating code comments, Javadoc, log messages or API error messages, and dangling references in test comments (`PLAN.md`, `feedback_yaml_list_value.md`).
- Translating descriptions in `docs/openapi/openapi-ge-televerse.yaml`.
- `AGENTS.md`, which is already in English.
- `NOTICE` and `LICENSE`.
- `img.png` and `img_1.png`: two identical images of the text "opensource@etat.ge.ch", not referenced anywhere; listed in the defect list as leftovers.
- Making English the reference language.

### Dependencies

#### Depends On

- None while the work is fork-only.

#### Blocks

- None. FEAT feat-1-icap-antivirus updates the English files only if this feature has landed first (its Task 150.120); this is an ordering note, not a block.

### Design Notes

**Naming.** `<name>.en.md` next to the source keeps each pair together in directory listings and is a common GitHub convention. The French file keeps its name, so existing links and upstream syncs are not affected.

**Why French files are not touched.** Each upstream sync brings new versions of the French files. Any line we add to them (a language switcher, a CHANGELOG entry) can conflict at every sync. While the work is fork-only, the language line lives only in the English files, and readers find the English versions through the repository file list. If the work goes upstream, the switcher in the French files, a CONTRIBUTING paragraph ("French is authoritative; `.en.md` files are best effort; changing only the French file is fine"), the README "Gouvernance et documents associés" list, the CHANGELOG entry, and the `publiccode.yml` English `description` block (with `documentation` and `apiDocumentation` pointing to the English files) become part of the upstream PR. `localisation.availableLanguages` stays `[fr]` in any case: it describes the software, whose messages are French only.

**Drift.** The source comment of REQ-008 makes the check a plain git query, with no extra tool. specmgr `check_translation_drift` is not used: it only handles specmgr documents. After each upstream sync: run the drift check, update the reported English files from the source diff, and update their source comment, in the same branch as the sync merge. These steps live in `AGENTS.md`, which stays in the fork. `CHANGELOG.en.md` will drift at each upstream release; it is updated from the diff like the other files.

**Order.** `README.md` last among the large files, because FEAT feat-1-icap-antivirus changes its Antivirus section. Before Task 110.160 starts, check whether feat-1-icap-antivirus has landed; if not, translate the current README and let feat-1-icap-antivirus update both versions.

**Large files and terms.** The CHANGELOG (661 lines) and README (790 lines) can be translated in parallel by section, then reviewed as one file. A glossary keeps terms and anchors consistent: recurring terms (for example `téléversement` to `upload`, `usager` to `user`, `fail-mode` unchanged) and the English heading text of the anchors used across files (`#conflits-de-session`, `#où-vit-la-chaîne-de-build`, `#analyse-de-sécurité--sast-sca-sbom`, `#signaler-une-vulnérabilité`, `#profils-de-taille-par-origine`, `#antivirus-clamav`, `#créer-une-session`).

**Known defects in the French sources** (starting list for Task 120.140): `CONTRIBUTING.md:37` and `:240` link to `README.md#contacts`, but the heading is `## Contact & Support`; `README.md:434` and `:441` use the stale `mvn -f public/pom.xml`; `CONTRIBUTING.md:163` says tests load no Spring context, but three do; `charte_open_source.md:16` says 8 domains, but lists 9; `SECURITY.md` "Périmètre" has no "Hors périmètre" part; `CHANGELOG.md:17` names a "Contacts" section that does not exist; `src/test/resources/fixtures/README.md` cites an internal note and documents 1 of 3 fixtures; `img.png` and `img_1.png` are unused.

### Related Decisions

- FEAT feat-1-icap-antivirus: ordering of the README translation.
- Open: whether and when to propose the translations upstream.

### Task List

#### Phase 100: Preparation

- [ ] Task 100.110: Write the glossary of terms and cross-file anchors.
- [ ] Task 100.120: Write the drift-check script (REQ-009).
- [ ] Task 100.130: Before Task 110.160, check whether FEAT feat-1-icap-antivirus has landed.

#### Phase 110: Translation

- [ ] Task 110.100: Translate `SECURITY.md`.
- [ ] Task 110.110: Translate `CONTRIBUTING.md`.
- [ ] Task 110.120: Translate `charte_open_source.md` with the notice of REQ-006.
- [ ] Task 110.130: Translate `src/test/resources/fixtures/README.md`.
- [ ] Task 110.140: Translate `docs/api.md`.
- [ ] Task 110.150: Translate `CHANGELOG.md` (full history, REQ-007).
- [ ] Task 110.160: Translate `README.md`, including the Mermaid diagram (REQ-010).

#### Phase 120: Links and checks

- [ ] Task 120.100: Add the language line and the source comment to each English file.
- [ ] Task 120.110: Fix internal links and anchors in the English files.
- [ ] Task 120.120: Run lychee and check the Mermaid rendering (ACC-002, ACC-003).
- [ ] Task 120.130: Review each pair section by section (ACC-004 to ACC-006).
- [ ] Task 120.140: Publish the defect list as an issue on dfch/ge-televerse-back (ACC-009).

#### Phase 130: Maintenance

- [ ] Task 130.100: Document the drift check and the sync steps in `AGENTS.md`.
- [ ] Task 130.110: Test the drift check and a sync merge (ACC-007, ACC-008).

## Progress

### Current Status

**As of 2026-12-03**: Planned and refined. Fork-only for now; GitHub issue dfch/ge-televerse-back#2. No translation started.

### Blockers

- None.

### Updates

<!-- Newest entry first -- prepend new entries directly below this comment. -->

#### 2026-12-03 13:50:00.000Z - Plan refined

Applied the plan review findings. Main changes: the work is fork-only for now, so French files stay untouched and the language line lives only in English files; a git-based drift check with a source commit in each English file replaces specmgr `check_translation_drift`; `publiccode.yml` changes move to a possible upstream proposal and `availableLanguages` stays `[fr]`; faithful translation with a separate defect list; CHANGELOG link definitions and English links; commit examples stay French; text-only language line; named check tools; acceptance criteria for every requirement.

#### 2026-12-03 13:25:00.000Z - Created

Plan drafted from the list of documentation files at upstream `opensource`@b9d4b9f.

### Decisions Made

<!-- Newest entry first -- prepend new entries directly below this comment. -->

#### 2026-12-03 14:10:00.000Z - Fork maintenance steps back in AGENTS.md

Supersedes "Fork maintenance steps outside AGENTS.md". `AGENTS.md` stays in the fork and is not part of upstream PRs, so the drift check and sync steps go there and no separate `docs/fork-maintenance.md` is needed.

#### 2026-12-03 14:05:00.000Z - Fork maintenance steps outside AGENTS.md

`AGENTS.md` goes into upstream PRs, so fork-only steps (drift check, sync of the English files) go to `docs/fork-maintenance.md`, which no upstream PR branch carries.

#### 2026-12-03 13:50:00.000Z - No upstream issue for now

The user decided not to open an upstream issue for the English documentation. The translations live in the fork; French files are not changed, so upstream syncs merge cleanly.

#### 2026-12-03 13:25:00.000Z - Translate the full CHANGELOG history

The user chose a full translation of `CHANGELOG.md`, not only new entries.

#### 2026-12-03 13:25:00.000Z - Naming with the .en.md suffix

The user asked for `README.en.md` and the same pattern for the other files.

### Related PRs / Commits

- None yet.
