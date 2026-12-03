---
classification: null
created: '2026-12-03T14:24:22.242+01:00'
id: feat-2-docs-en
status: planning
type: feat
updated: '2026-12-03T18:40:11.000+01:00'
version: 1.3.0
---

# Feature: English versions of the documentation

## Plan

### Overview

The repository documentation is written in French, as upstream CONTRIBUTING.md requires. This feature adds an English counterpart next to each French document (`README.md` gets `README.en.md`, and so on), so non-French-speaking users and contributors can use the project. French stays the reference version.

GitHub issue: dfch/ge-televerse-back#2. For now, the translations live in the fork only: no upstream issue is opened (decision of 2026-12-03). The plan is written so the fork stays easy to sync with upstream, and so the work can still be proposed upstream later. If it is, CONTRIBUTING.md:108-112 ("documentation in French") is the rule to discuss in that upstream issue, and this FEAT is renamed to the upstream issue number.

### Requirements

- REQ-001: Each Markdown documentation file listed in Scope has an English counterpart in the same directory, named with the `.en.md` suffix before the extension.
- REQ-002: The English text is a complete and faithful translation of the French source at the time of translation; nothing is summarized, left out or corrected. Defects found in the French source are added to the running defect list as they are found (published by Task 120.140), not fixed in the translation.
- REQ-003: These stay as in the source, in code formatting or not: code identifiers, endpoints, HTTP status codes, error codes, configuration keys, environment variables, metric names, file paths, code blocks other than `mermaid` blocks (whose labels are translated under REQ-010), commit-message examples (upstream requires French commits, for example `fix(sécurité): …`), and CHANGELOG section names when they are quoted as instructions to contributors (`Non publié`, `Ajouté`, `Modifié`, `Corrigé`, `Sécurité`). French comments inside code blocks therefore stay French in the English files; this is expected and is not a translation gap.
- REQ-004: Each English file has a language line, with no images or flags, directly below its H1. Its exact markup is `[Français](<French file>) | **English**`, with the relative link to the French source, for example `[Français](README.md) | **English**` in `README.en.md`. This feature does not change French files (see Design Notes).
- REQ-005: Internal links in an English file point to the English counterpart when one exists, and to the French file otherwise; anchors are updated to the English headings. Links that are already broken in the French source are kept as they are and added to the defect list.
- REQ-006: `charte_open_source.en.md` has, directly below the language line of REQ-004, a notice that it is an unofficial translation, and that the authoritative text is the French charter in republique-et-canton-de-geneve/strategie-open-source. That repository published no English charter on 2026-12-03; if it publishes one, the notice links to it. The file order is: source comment (REQ-008), H1, language line, notice, then the translated text.
- REQ-007: `CHANGELOG.en.md` translates the full history, keeps the version headings, dates and the ` — ` separator, maps the section headings (`Non publié` to `Unreleased`, `Ajouté` to `Added`, `Modifié` to `Changed`, `Corrigé` to `Fixed`, `Sécurité` to `Security`), renames the matching link reference definitions at the end of the file (`[Non publié]:` to `[Unreleased]:`), and links the English pages of Keep a Changelog and SemVer.
- REQ-008: Each English file records, in an HTML comment on its first line, the French source file and the commit it was translated from, for example `<!-- source: README.md@b9d4b9f -->`. The commit is an upstream `opensource` commit, never a fork commit: French files change only upstream or in fork commits that update the English file too (Design Notes "Drift"), and fork commits disappear when the fork history is regrouped onto the upstream base. The comment is written when the translation of the file starts, from the upstream commit the French text is taken from. When the French text also contains fork commits that are not yet upstream (for example from FEAT feat-1-icap-antivirus), the comment lists them after `covers:`, for example `<!-- source: README.md@b9d4b9f covers: 1a2b3c4 5d6e7f8 -->`.
- REQ-009: A drift check lists every English file whose French source changed since the recorded commit, and prints the diff of the source. A commit counts as a change when it touches the source and is in `git log <sha>..HEAD -- <source>`, except when the same commit also changes the English file (a fork change already translated) or is listed after `covers:` in the source comment. The check warns about each `covers:` commit that is not reachable from `HEAD`. It runs after each upstream sync, before merging any fork branch that touches a French source in Scope, and on this feature's own branch, rebased on the current `fork/main`, before it merges (Task 120.150).
- REQ-010: The Mermaid diagram of `README.en.md` has its labels translated; the circled flow numbers ①-⑤ stay the same as in the French diagram, and the text that cites them matches.
- REQ-011: `publiccode.yml` is not changed while the translations are fork-only; the English `description` block is part of the upstream proposal (see Design Notes).

### Acceptance Criteria

- [ ] ACC-001: Every Markdown file in Scope has its `.en.md` counterpart with the language line of REQ-004, in its exact markup, and the source comment of REQ-008 naming an upstream commit: `git merge-base --is-ancestor <sha> upstream/opensource` succeeds for each source comment, and each `covers:` commit is reachable from `HEAD`.
- [ ] ACC-002: `lychee --offline --include-fragments` over the English files in Scope reports no broken link or anchor other than those in the defect list.
- [ ] ACC-003: The Mermaid diagram of `README.en.md` renders locally with mermaid-cli and then on GitHub, with the same flow numbers as the French one, and each flow number cited in the text of `README.en.md` names the same step as in the diagram.
- [ ] ACC-004: For each pair, the pair-comparison script (Task 100.150) and a review show the same heading structure and count, the same tables (rows and columns), byte-identical code blocks other than `mermaid` blocks (those are checked by ACC-003), and the same inline code values (REQ-002, REQ-003), with the allowed differences of REQ-005 (link targets) and REQ-007 (CHANGELOG headings and link definitions).
- [ ] ACC-005: `charte_open_source.en.md` contains the notice of REQ-006, in the order REQ-006 gives.
- [ ] ACC-006: `CHANGELOG.en.md` has the same versions and dates as `CHANGELOG.md`, the section headings of REQ-007, working `[Unreleased]` and version links, and links to the English pages of Keep a Changelog and SemVer.
- [ ] ACC-007: The drift check reports nothing right after translation, also for a file whose source comment has a `covers:` list. It reports `README.en.md` and prints the source diff when a test commit changes only `README.md`, and reports nothing when a test commit changes `README.md` and `README.en.md` together. The test commits are made on a throwaway branch that is never pushed.
- [ ] ACC-008: A sync of upstream `opensource` into the fork after this feature merges without conflict in the French files. If upstream has no new commit at test time, the test merges a throwaway branch of `upstream/opensource` with one test commit that changes a French file in Scope; that branch is never pushed.
- [ ] ACC-009: The defect list is published as an issue on dfch/ge-televerse-back.
- [ ] ACC-010: The diff of this feature's branch against its base contains no change to a French documentation file or to `publiccode.yml` (REQ-004, REQ-011).
- [ ] ACC-011: No link in an English file in Scope targets a French file that has an `.en.md` counterpart (REQ-005), checked with a grep over the English files.

### Scope

#### Included

- `README.md` to `README.en.md`
- `docs/api.md` to `docs/api.en.md`
- `CONTRIBUTING.md` to `CONTRIBUTING.en.md`
- `SECURITY.md` to `SECURITY.en.md`
- `CHANGELOG.md` to `CHANGELOG.en.md`, full history
- `charte_open_source.md` to `charte_open_source.en.md`, marked as unofficial
- `src/test/resources/fixtures/README.md` to `src/test/resources/fixtures/README.en.md`
- The drift-check script `bin/100-120-00-check-translation-drift.sh` (bash) and its use after upstream syncs and on fork changes to French sources, documented in `AGENTS.md`
- The pair-comparison script `bin/100-150-00-compare-translation-pair.py` (Python 3, standard library only)
- The glossary `glossary.md` and the running defect list `defects.md`, until the defect list is published as an issue

Paths in this list are relative to `.specmgr/feat/feat-2-docs-en/`, like the scripts of FEAT feat-1-code-review. They stay in the fork: the FEAT directories are not part of upstream PRs (feat-1-icap-antivirus Task 150.130).

#### Explicitly Out Of Scope

- Changing any French documentation file, or `publiccode.yml`, in this feature while the work is fork-only.
- Translating code comments, Javadoc, log messages or API error messages.
- Fixing dangling references in test comments (`PLAN.md`, `feedback_yaml_list_value.md`).
- Translating descriptions in `docs/openapi/openapi-ge-televerse.yaml`.
- Translating `AGENTS.md`, which is already in English. Task 130.100 adds rules to it, but does not translate it.
- `NOTICE` and `LICENSE`.
- `img.png` and `img_1.png`: two identical images of the text "opensource@etat.ge.ch", not referenced anywhere; listed in the defect list as leftovers.
- Making English the reference language.

### Dependencies

#### Depends On

- None while the work is fork-only.

#### Blocks

- None. FEAT feat-1-icap-antivirus updates the English files only if this feature has landed (merged into `fork/main`) first (its Task 150.120); otherwise Task 120.150 of this feature translates its changes. This is an ordering note, not a block.

### Design Notes

**Naming.** `<name>.en.md` next to the source keeps each pair together in directory listings and is a common GitHub convention. The French file keeps its name, so existing links and upstream syncs are not affected.

**Why French files are not touched.** Each upstream sync brings new versions of the French files. Any line we add to them (a language switcher, a CHANGELOG entry) can conflict at every sync. While the work is fork-only, the language line lives only in the English files, and readers find the English versions through the repository file list. If the work goes upstream, the switcher in the French files, a CONTRIBUTING paragraph ("French is authoritative; `.en.md` files are best effort; changing only the French file is fine"), the README "Gouvernance et documents associés" list, the CHANGELOG entry, and the `publiccode.yml` English `description` block (with `documentation` and `apiDocumentation` pointing to the English files) become part of the upstream PR. `localisation.availableLanguages` stays `[fr]` in any case: it describes the software, whose messages are French only. For the same reason this feature adds no `CHANGELOG.md` `[Non publié]` entry, although `AGENTS.md` asks for one (see Decisions Made).

**Branches and commits.** The `AGENTS.md` rule "branch from `develop`, PRs target `develop`" is for upstream work; the fork has no `develop` branch. This feature branches from `fork/main` and its PR targets `fork/main`. Commit messages follow `AGENTS.md`: French Conventional Commits, for example `docs(en): ajout de SECURITY.en.md`.

**Drift.** The source comment of REQ-008 makes the check a plain git query, with no extra tool. specmgr `check_translation_drift` is not used: it only handles specmgr documents. The source commit is always an upstream commit, because fork commits do not survive when the fork history is regrouped onto the upstream base. Three cases:

- After each upstream sync: run the drift check, update the reported English files from the source diff, and set their source comment to the upstream commit just merged, in the same branch as the sync merge.
- When a fork branch changes a French source in Scope (for example feat-1-icap-antivirus Task 150.100): the same commit updates the `.en.md` file and keeps its source comment. The drift check skips such commits. When upstream later merges the same change, the check reports it once; the translator confirms that the English file already matches and moves the source comment to that upstream commit.
- When a translation starts from a French text that already contains fork commits (for example feat-1-icap-antivirus changes that landed before Task 110.160 or Task 120.150), those commits go in the `covers:` list of the source comment, so the check does not report text that is already translated. When the fork history is regrouped onto the upstream base, the listed commits get new ids: the check warns about the old ids and reports the new commits once; the translator confirms and replaces the ids. When upstream merges the change, the translator moves the source comment to that upstream commit and removes the ids from `covers:`.

The skip rule has a blind spot, accepted on purpose: a commit that changes the French source and the English file for an unrelated reason (for example an English typo fix) is skipped even if the French change is not translated. The control is the commit review: the rule in `AGENTS.md` (Task 130.100) requires that a commit touching both files translates the French change.

These steps live in `AGENTS.md`, which stays in the fork. `CHANGELOG.en.md` will drift at each upstream release; it is updated from the diff like the other files.

**Order.** `README.md` last among the large files, because FEAT feat-1-icap-antivirus changes its Antivirus section. "Landed" means merged into `fork/main`, on both sides. If feat-1-icap-antivirus has landed when Task 110.160 starts, translate the current README and list its commits after `covers:`. If it lands later, while this feature's branch is still open, Task 120.150 rebases this branch on `fork/main`, and the drift check reports the English files whose French source it changed (`README.md`, and also `docs/api.md` and `CHANGELOG.md` if it changes them); this branch translates those changes and lists the feat-1-icap-antivirus commits after `covers:`. If it lands after this feature, feat-1-icap-antivirus updates the English files in the same commits as the French ones (Design Notes "Drift"). In all three cases, anchor changes are part of the same English update: feat-1-icap-antivirus Task 150.100 rewrites the Antivirus section, so the heading at `README.md:125`, its anchor `#antivirus-clamav` (linked at `README.md:282`), the links to it and the glossary entry change together. Its French changes are fork commits meant for an upstream PR; they are not part of this feature, and ACC-010 and ACC-008 apply to this feature's changes only.

**Large files and terms.** The CHANGELOG (661 lines) and README (790 lines) can be translated in parallel by section, then reviewed as one file. A glossary keeps terms and anchors consistent: recurring terms (for example `téléversement` to `upload`, `usager` to `user`, `fail-mode` unchanged) and the English heading text of every anchor used in a link. Task 100.110 builds the anchor list with a grep for `](…#…)` over the files in Scope. At planning time, the cross-file anchors are `docs/api.md#conflits-de-session`, `CONTRIBUTING.md#où-vit-la-chaîne-de-build`, `README.md#structure-du-projet` and the broken `README.md#contacts`; the other anchors (`#créer-une-session`, `#principe`, `#distribution-multi-pods`, `#antivirus-clamav`, `#profils-de-taille-par-origine`, `#déploiement`, `#analyse-de-sécurité--sast-sca-sbom`, `#signaler-une-vulnérabilité`, `#contraintes-de-build-pour-les-contributeurs-externes`, `#conventions-de-code`, and `#conflits-de-session` inside `docs/api.md`) are used within one file.

**Per-file translation steps.** Each Phase 110 task follows these steps: write the source comment of REQ-008 first, from the upstream commit the French text is taken from, with the `covers:` list if needed; add the H1 and the language line of REQ-004; translate; add each defect found to the running defect list; add new terms to the glossary.

**If proposed upstream.** The fork-only rules no longer apply in an upstream PR. Checklist: the French-file changes listed in "Why French files are not touched" join the PR; source comments keep their format and drop their `covers:` lists, which name fork commits; the `AGENTS.md` rules of Task 130.100 stay in the fork, and the rule "a commit that changes a French source updates its `.en.md` file, or leaves the drift check to report it" goes into the CONTRIBUTING paragraph instead; the drift-check script moves out of `.specmgr/` to a path upstream agrees to, or stays in the fork; the glossary and defect list stay in the fork.

**Known defects in the French sources** (starting list for Task 120.140): `CONTRIBUTING.md:37` and `:240` link to `README.md#contacts`, but the heading is `## Contact & Support`; `README.md:435` and `:441` use the stale `mvn -f public/pom.xml`; `CONTRIBUTING.md:163` says tests load no Spring context, but three do; `charte_open_source.md:16` says 8 domains, but lists 9; `SECURITY.md` "Périmètre" has no "Hors périmètre" part; `CHANGELOG.md:17` names a "Contacts" section that does not exist; `src/test/resources/fixtures/README.md` cites an internal note and documents 1 of 3 fixtures; `img.png` and `img_1.png` are unused.

### Related Decisions

- FEAT feat-1-icap-antivirus: ordering of the README translation, and its Task 150.120 updates the English files in the same commits as the French ones (Design Notes "Drift"). "Landed" means merged into `fork/main` on both sides; Task 120.150 covers the case where it lands while this feature's branch is open (Design Notes "Order").
- Open: whether and when to propose the translations upstream. Owner: the fork maintainer. Revisit when the upstream PR of feat-1-icap-antivirus has been reviewed.

### Task List

#### Phase 100: Preparation

- [ ] Task 100.110: Write the glossary of terms, and build the full list of anchors used in links with a grep over the files in Scope.
- [ ] Task 100.120: Write the drift-check script (REQ-009), including the skip of commits that also change the English file or are listed after `covers:`, and the warning for `covers:` commits not reachable from `HEAD`.
- [ ] Task 100.140: Install lychee and mermaid-cli; check that the installed lychee supports `--include-fragments`, and that it builds heading fragments the way GitHub does for accents (`#où-vit-la-chaîne-de-build`), a double dash (`#analyse-de-sécurité--sast-sca-sbom`) and `&` (`## Contact & Support`), with a small test file that has one good and one broken link for each; if it does not, record the exceptions for ACC-002. Record both versions in the script header or `AGENTS.md`.
- [ ] Task 100.150: Write the pair-comparison script (ACC-004): for one French file and its English counterpart, compare heading levels and count, table rows and columns, code blocks byte for byte except `mermaid` blocks, and inline code values; skip link targets (REQ-005) and the CHANGELOG headings and link definitions (REQ-007); print each difference with its line numbers.

#### Phase 110: Translation

- [ ] Task 110.100: Translate `SECURITY.md`, with the per-file steps.
- [ ] Task 110.110: Translate `CONTRIBUTING.md`, with the per-file steps.
- [ ] Task 110.120: Translate `charte_open_source.md` with the notice of REQ-006, with the per-file steps.
- [ ] Task 110.130: Translate `src/test/resources/fixtures/README.md`, with the per-file steps.
- [ ] Task 110.140: Translate `docs/api.md`, with the per-file steps.
- [ ] Task 110.150: Translate `CHANGELOG.md` (full history, REQ-007), with the per-file steps.
- [ ] Task 110.160: Check whether FEAT feat-1-icap-antivirus has landed (Design Notes "Order"), then translate `README.md`, including the Mermaid diagram (REQ-010), with the per-file steps.

#### Phase 120: Links and checks

- [ ] Task 120.100: Check that each English file has its source comment and its language line in the exact markup, and run the `git merge-base --is-ancestor` check of ACC-001 on each source comment.
- [ ] Task 120.110: Retarget internal links and anchors in the English files per REQ-005; keep links that are broken in the French source.
- [ ] Task 120.120: Run lychee, the link grep of ACC-011, and the mermaid-cli rendering; check the Mermaid rendering on GitHub after the push (ACC-002, ACC-003, ACC-011).
- [ ] Task 120.130: Run the pair-comparison script and review each pair section by section (ACC-004 to ACC-006).
- [ ] Task 120.140: Publish the defect list as an issue on dfch/ge-televerse-back (ACC-009).
- [ ] Task 120.150: Before merging, rebase this branch on the current `fork/main` and run the drift check on it; translate each reported change (for example from FEAT feat-1-icap-antivirus, Design Notes "Order"), list the fork commits after `covers:`, and run the drift check again until it reports nothing.

#### Phase 130: Maintenance

- [ ] Task 130.100: Update `AGENTS.md`: the drift check and the sync steps; the rule that a fork commit changing a French source in Scope updates the `.en.md` file in the same commit; that a commit touching both files translates the French change (the control for the skip rule's blind spot); that source comments name upstream commits only, with fork commits in `covers:`, and how `covers:` ids are updated after a regroup and removed after an upstream merge; that `.en.md` files (and `AGENTS.md`) are in English, an exception to "docs are in French"; and that API changes also update `docs/api.en.md`.
- [ ] Task 130.110: Test the drift check, a sync merge and the diff of ACC-010 (ACC-007, ACC-008, ACC-010), with the throwaway branches of ACC-007 and ACC-008.

## Progress

### Current Status

**As of 2026-12-03**: Planned and refined three times. Fork-only for now; GitHub issue dfch/ge-televerse-back#2. No translation started.

### Blockers

- None.

### Updates

<!-- Newest entry first -- prepend new entries directly below this comment. -->

#### 2026-12-03 17:40:11.000Z - Plan refined a third time

Applied the third refinement review. Main changes: source comments can list fork commits after `covers:`, so the drift check does not report French text that was already translated (for example feat-1-icap-antivirus changes); `mermaid` blocks are excluded from the byte-identical code-block rule; new Task 100.150 writes the pair-comparison script; script, glossary and defect-list paths are in Scope and stay in the fork; "landed" means merged into `fork/main`, and new Task 120.150 rebases and runs the drift check before merging; objective check that source comments name upstream commits; throwaway branches for the ACC-007 and ACC-008 tests; the blind spot of the skip rule is accepted, with commit review as the control; the language line is written in the per-file steps, before the charter notice; Task 100.140 also checks how lychee builds heading fragments; anchor changes from feat-1-icap-antivirus; an "If proposed upstream" checklist; the out-of-scope `AGENTS.md` line now names translation only; the old decision of 13:46:16Z is marked as superseded. Notes: Phase 100 has started at Task 100.110 since the plan was created, so no Task 100.100 was ever retired; the commit after the 15:11:19Z entry (50d76c6) only corrected the timestamps of the headings below; republique-et-canton-de-geneve/strategie-open-source has no English charter.

#### 2026-12-03 15:11:19.000Z - Plan refined again

Applied the second refinement review. Main changes: the drift check also covers French changes made in fork commits, which update the English file in the same commit and are skipped by the check; source comments name upstream commits only and are written when translation starts; new acceptance criteria for unchanged French files (ACC-010) and English link targets (ACC-011), and the missing parts of ACC-003, ACC-006 and ACC-007; exact language-line markup and file order of the charter notice; branch, commit and CHANGELOG rules relative to `AGENTS.md`; Task 130.100 covers the `AGENTS.md` exceptions for English files and `docs/api.en.md`; Task 100.130 retired and its check moved into Task 110.160; new Task 100.140 installs lychee and mermaid-cli; anchor list built by grep; README defect line corrected to 435. Also records the two decisions of 13:46Z and 13:47Z about where the fork maintenance steps live, which ended with `AGENTS.md`.

#### 2026-12-03 13:39:30.000Z - Plan refined

Applied the plan review findings. Main changes: the work is fork-only for now, so French files stay untouched and the language line lives only in English files; a git-based drift check with a source commit in each English file replaces specmgr `check_translation_drift`; `publiccode.yml` changes move to a possible upstream proposal and `availableLanguages` stays `[fr]`; faithful translation with a separate defect list; CHANGELOG link definitions and English links; commit examples stay French; text-only language line; named check tools; acceptance criteria for every requirement.

#### 2026-12-03 13:24:22.000Z - Created

Plan drafted from the list of documentation files at upstream `opensource`@b9d4b9f.

### Decisions Made

<!-- Newest entry first -- prepend new entries directly below this comment. -->

#### 2026-12-03 17:40:11.000Z - Fork commits already in a translated text are listed in the source comment

A translation can start from French text that contains fork commits not yet upstream. The source comment still names an upstream commit (REQ-008) and lists those fork commits after `covers:`; the drift check skips them. The ids are updated when the fork history is regrouped and removed when upstream merges the change.

#### 2026-12-03 15:11:19.000Z - No CHANGELOG entry while fork-only

`AGENTS.md` asks for a `CHANGELOG.md` `[Non publié]` entry for user-visible changes. This feature adds none: the entry would change a French file and conflict at upstream syncs. It becomes part of the upstream PR if the work is proposed upstream.

#### 2026-12-03 15:11:19.000Z - French changes made in the fork update the English file in the same commit

A fork commit that changes a French source in Scope also updates its `.en.md` file; the drift check skips such commits. Source comments name upstream commits only, so they stay valid when the fork history is regrouped onto the upstream base.

#### 2026-12-03 13:47:10.000Z - Fork maintenance steps back in AGENTS.md

Supersedes "Fork maintenance steps outside AGENTS.md". `AGENTS.md` stays in the fork and is not part of upstream PRs, so the drift check and sync steps go there and no separate `docs/fork-maintenance.md` is needed.

#### 2026-12-03 13:46:16.000Z - Fork maintenance steps outside AGENTS.md (superseded)

Superseded by "Fork maintenance steps back in AGENTS.md" (13:47:10Z); `docs/fork-maintenance.md` is not planned. Original decision: `AGENTS.md` goes into upstream PRs, so fork-only steps (drift check, sync of the English files) go to `docs/fork-maintenance.md`, which no upstream PR branch carries.

#### 2026-12-03 13:40:12.000Z - No upstream issue for now

The user decided not to open an upstream issue for the English documentation. The translations live in the fork; French files are not changed, so upstream syncs merge cleanly.

#### 2026-12-03 13:24:22.000Z - Translate the full CHANGELOG history

The user chose a full translation of `CHANGELOG.md`, not only new entries.

#### 2026-12-03 13:24:22.000Z - Naming with the .en.md suffix

The user asked for `README.en.md` and the same pattern for the other files.

### Related PRs / Commits

- None yet.
