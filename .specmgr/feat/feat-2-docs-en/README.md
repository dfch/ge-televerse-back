---
classification: null
created: '2026-12-03T14:24:22.242+01:00'
id: feat-2-docs-en
status: done
type: feat
updated: '2026-12-04T12:45:37.000+01:00'
version: 1.4.1
---

# Feature: English versions of the documentation

## Plan

### Overview

The repository documentation is written in French, as upstream CONTRIBUTING.md requires. This feature adds an English counterpart next to each French document (`README.md` gets `README.en.md`, and so on), so non-French-speaking users and contributors can use the project. French stays the reference version.

GitHub issue: dfch/ge-televerse-back#2. For now, the translations live in the fork only: no upstream issue is opened (decision of 2026-12-03). French files are not changed, so upstream syncs stay conflict-free. If the work is proposed upstream later, CONTRIBUTING.md:108-112 ("documentation in French") is the rule to discuss, and the upstream issue number is recorded in this Overview; the FEAT id stays the same.

### Requirements

- REQ-001: Each Markdown file listed in Scope has an English counterpart in the same directory, named with the `.en.md` suffix (`README.md` to `README.en.md`).
- REQ-002: The English text is a complete and faithful translation of the French source; nothing is summarized, left out or corrected. Defects found in the French text are added to the defects issue (Task 100.160), not fixed in the translation.
- REQ-003: These stay as in the source: code identifiers, endpoints, HTTP status codes, error codes, configuration keys, environment variables, metric names, file paths, code blocks (French comments in them included), commit-message examples (upstream requires French commits), and CHANGELOG section names quoted as instructions to contributors (`Non publié`, `Ajouté`, …). Exception: the labels of the `README.md` Mermaid diagram are translated, and its flow numbers ①-⑤ stay the same.
- REQ-004: Each English file starts with the source comment of REQ-008, then its H1, then the language line `[Français](<French file>) | **English**`, for example `[Français](README.md) | **English**`.
- REQ-005: Internal links in an English file point to the English counterpart, with the English heading anchor. When the link text is the file name, it shows the English name too (`[SECURITY.en.md](SECURITY.en.md)`); file names in inline code stay unchanged (REQ-003). A link that is broken in the French source points to the heading it obviously means (for example `README.md#contacts` becomes `README.en.md#contact--support`), and the broken French link goes into the defects issue.
- REQ-006: `charte_open_source.en.md` has, below the language line, a notice that it is an unofficial translation and that the authoritative text is the French charter in republique-et-canton-de-geneve/strategie-open-source.
- REQ-007: `CHANGELOG.en.md` translates the full history, keeps versions and dates, maps the section headings (`Non publié` to `Unreleased`, `Ajouté` to `Added`, `Modifié` to `Changed`, `Corrigé` to `Fixed`, `Sécurité` to `Security`) and the matching link definitions (`[Non publié]:` to `[Unreleased]:`, same URL), and links the English pages of Keep a Changelog and SemVer.
- REQ-008: The source comment on the first line names the French source, by its path from the repository root, and the `upstream/opensource` commit whose text the English file matches, for example `<!-- source: docs/api.md@b9d4b9f -->`.
- REQ-009: Drift is found from git history, in two checks (Design Notes "Drift"): the upstream check lists the commits in `<sha>..upstream/opensource` that touch the source; the fork check shows the diff between `upstream/opensource` and `HEAD` for the source, that is, French changes made in the fork that are not upstream yet.
- REQ-010: This feature changes no French documentation file and not `publiccode.yml`.

### Acceptance Criteria

- [ ] ACC-001: Every file in Scope has its `.en.md` counterpart, starting with the source comment, H1 and language line of REQ-004, and `git merge-base --is-ancestor <sha> upstream/opensource` succeeds for each source comment.
- [ ] ACC-002: `lychee --offline --include-fragments` over the English files reports no broken link or anchor other than the `https://…` of the quoted log message (README.md:600 in French), which lychee cannot parse, and `grep` finds no link from an English file to a French file in Scope (REQ-005).
- [ ] ACC-003: The Mermaid diagram of `README.en.md` renders on GitHub with the same flow numbers as the French one, and the text cites the same step for each number.
- [ ] ACC-004: A side-by-side review of each pair finds the same headings, tables and code blocks, and the same inline code values (REQ-002, REQ-003).
- [ ] ACC-005: `charte_open_source.en.md` has the notice of REQ-006.
- [ ] ACC-006: `CHANGELOG.en.md` has the same versions and dates as `CHANGELOG.md`, the headings of REQ-007, a definition for every reference-style link with the same URL as in French, and links to the English pages of Keep a Changelog and SemVer.
- [ ] ACC-007: Right after translation, the upstream check reports nothing. With the source comment of `README.en.md` temporarily set to an older upstream commit (`edb530e`, the first upstream commit), it lists `8e3c5be`, the upstream commit that changed `README.md` since then. The fork check shows exactly the fork's French changes (none, or those of FEAT feat-1-icap-antivirus if it has landed), and each of them is in the English file.
- [ ] ACC-008: The diff of this feature's branch against `fork/main` changes no French documentation file and not `publiccode.yml` (REQ-010).
- [ ] ACC-009: The defects issue on dfch/ge-televerse-back lists every defect found during translation.

### Scope

#### Included

- `README.md` to `README.en.md`
- `docs/api.md` to `docs/api.en.md`
- `CONTRIBUTING.md` to `CONTRIBUTING.en.md`
- `SECURITY.md` to `SECURITY.en.md`
- `CHANGELOG.md` to `CHANGELOG.en.md`, full history
- `charte_open_source.md` to `charte_open_source.en.md`, marked as unofficial
- `src/test/resources/fixtures/README.md` to `src/test/resources/fixtures/README.en.md`
- The two drift checks, as commands in a short `AGENTS.md` section (Task 130.100). No script.
- A glossary of terms and anchors, `.specmgr/feat/feat-2-docs-en/glossary.md`, as a working note that stays in the fork.

#### Explicitly Out Of Scope

- Changing any French documentation file, or `publiccode.yml`, while the work is fork-only.
- Fixing the defects of the French sources; they go into the defects issue.
- Translating code comments, Javadoc, log messages, API error messages or the OpenAPI descriptions.
- Translating `AGENTS.md`, which is already in English.
- `NOTICE`, `LICENSE`, and the unused `img.png` and `img_1.png`.
- Making English the reference language.

### Dependencies

#### Depends On

- None.

#### Blocks

- None. FEAT feat-1-icap-antivirus changes French files in the fork; see Design Notes "Order".

### Design Notes

**Naming.** `<name>.en.md` next to the source keeps each pair together and is a common GitHub convention. French file names do not change, so existing links and upstream syncs are not affected.

**Why French files are not touched.** Each upstream sync brings new versions of the French files, and any line added to them in the fork can conflict at every sync. So the language line exists only in the English files, and this feature adds no `CHANGELOG.md` entry, although `AGENTS.md` asks for one. If the work goes upstream, the PR adds a language line to the French files, a CONTRIBUTING paragraph ("French is authoritative; `.en.md` files are best effort"), the CHANGELOG entry and the English `description` of `publiccode.yml`.

**Branches and commits.** The fork has no `develop` branch: this feature branches from `fork/main` and its PR targets `fork/main`. Commit messages are French Conventional Commits, for example `docs(en): ajout de SECURITY.en.md`.

**Drift.** Both checks read git history only. The upstream check compares against `upstream/opensource`, not `HEAD`: upstream commits are never rewritten, so the recorded commit stays valid when the fork history is regrouped onto a new upstream base, and fork commits never show up in it.

- Upstream check, after each `git fetch upstream` and sync: for each English file, read the source and the commit from its first line, then run `git log --oneline <sha>..upstream/opensource -- <source>`. For each file it reports, translate `git diff <sha> upstream/opensource -- <source>` and set the comment to the short id of `upstream/opensource`.
- Fork check, before merging a fork branch that changes a French file in Scope: `git diff upstream/opensource HEAD -- <source>` shows the fork's own French changes. The rule is that the same commit updates the English file and leaves the source comment unchanged; the reviewer checks that each change in this diff is in the English file.
- When upstream later merges a fork change, the upstream check reports it once; the translator confirms that the English file already matches and moves the comment to the new upstream commit.

`git log` relies on reachability, not dates, so an upstream commit merged late is still listed. Why not "French commits since the last commit that touched the English file": a rebase or regroup replays the English commits after the new upstream commits, which hides them.

**Order.** FEAT feat-1-icap-antivirus rewrites the Antivirus section of `README.md` in the fork, so `README.md` is translated last (Task 110.160). "Landed" means merged into `fork/main`.

- It lands before Task 110.160: translate the current `README.md`, its changes included; the source comment names `upstream/opensource`, and the fork check shows its changes, which are already translated.
- It lands while this branch is open: Task 120.150 rebases this branch and translates what the fork check shows.
- It lands after this feature: its Task 150.120 updates the English files in the same commits as the French ones.

In each case the heading `README.md:125`, its anchor `#antivirus-clamav` (linked at `README.md:282`), the English links to it and the glossary change together.

**Large files and terms.** The CHANGELOG (661 lines) and README (790 lines) can be translated in parallel by section, then reviewed as one file. The glossary keeps recurring terms consistent (for example `téléversement` to `upload`, `usager` to `user`) and lists the English heading of every anchor used in a link. Task 100.110 builds the anchor list with a grep for `](…#…)` over the files in Scope.

**Per-file steps.** Each Phase 110 task: write the source comment with the short id of `upstream/opensource`, the H1 and the language line; translate; add defects to the defects issue and new terms to the glossary.

**Known defects in the French sources** (for Task 100.160): `CONTRIBUTING.md:37` and `:240` link to `README.md#contacts`, but the heading is `## Contact & Support`; `README.md:435` and `:441` use the stale `mvn -f public/pom.xml`; `CONTRIBUTING.md:163` says tests load no Spring context, but three do; `charte_open_source.md:16` says 8 domains, but lists 9; `SECURITY.md` "Périmètre" has no "Hors périmètre" part; `CHANGELOG.md:17` names a "Contacts" section that does not exist; `src/test/resources/fixtures/README.md` cites an internal note and documents 1 of 3 fixtures; `img.png` and `img_1.png` are unused.

### Related Decisions

- FEAT feat-1-icap-antivirus: ordering of the README translation (Design Notes "Order"); its Task 150.120 updates the English files in the same commits as the French ones if this feature has landed.
- Open: whether and when to propose the translations upstream. Owner: the fork maintainer.

### Task List

#### Phase 100: Preparation

- [x] Task 100.110: Start the glossary, with the list of anchors used in links (grep over the files in Scope).
- [x] Task 100.140: Install lychee and mermaid-cli. Check once that lychee builds heading fragments like GitHub for accents, a double dash and `&` (`#où-vit-la-chaîne-de-build`, `#analyse-de-sécurité--sast-sca-sbom`, `## Contact & Support`); where it does not, check those anchors on GitHub by hand.
- [x] Task 100.160: Open the defects issue (dfch/ge-televerse-back#11) on dfch/ge-televerse-back with the known defects (Design Notes); defects found later are added to it as comments.

#### Phase 110: Translation

- [x] Task 110.100: Translate `SECURITY.md`, with the per-file steps.
- [x] Task 110.110: Translate `CONTRIBUTING.md`, with the per-file steps.
- [x] Task 110.120: Translate `charte_open_source.md` with the notice of REQ-006, with the per-file steps.
- [x] Task 110.130: Translate `src/test/resources/fixtures/README.md`, with the per-file steps.
- [x] Task 110.140: Translate `docs/api.md`, with the per-file steps.
- [x] Task 110.150: Translate `CHANGELOG.md` (full history, REQ-007), with the per-file steps.
- [x] Task 110.160: Translate `README.md`, including the Mermaid diagram (REQ-003), with the per-file steps (Design Notes "Order").

#### Phase 120: Links and checks

- [x] Task 120.100: Check the source comment, H1 and language line of each English file, and run the `git merge-base --is-ancestor` check (ACC-001).
- [x] Task 120.110: Point internal links and anchors to the English files and headings (REQ-005).
- [x] Task 120.120: Run lychee and the link grep, and check the Mermaid rendering on GitHub after the push (ACC-002, ACC-003).
- [x] Task 120.130: Review each pair side by side (ACC-004 to ACC-006).
- [x] Task 120.150: As the last step before merging, after Phase 130: rebase this branch on `fork/main`, run both drift checks, translate what they report, and check ACC-008.

#### Phase 130: Maintenance

- [x] Task 130.100: Add a short section to `AGENTS.md`: the two drift checks and when to run them; a fork commit that changes a French file in Scope updates its `.en.md` file in the same commit; `.en.md` files are in English, an exception to "docs are in French"; API changes also update `docs/api.en.md`.
- [x] Task 130.110: Test the drift checks as ACC-007 describes.

## Progress

### Current Status

**As of 2026-12-04**: Done. All tasks done; ACC-001 to ACC-009 pass. PR dfch/ge-televerse-back#12 merged into `fork/main` (merge commit 4303975, 2026-12-04 09:05:52Z). Fork-only; GitHub issue dfch/ge-televerse-back#2; defects in dfch/ge-televerse-back#11.

### Blockers

- None.

### Updates

<!-- Newest entry first -- prepend new entries directly below this comment. -->

#### 2026-12-04 11:45:37.000Z - Merged, done

PR dfch/ge-televerse-back#12 was merged into `fork/main` (merge commit 4303975). Status set to done. The English translations now follow the maintenance rules of AGENTS.md "English translations".

#### 2026-12-04 08:56:33.000Z - Task 120.150 done, PR opened

`upstream/opensource` is still `b9d4b9f` and the branch already contains local `fork/main`, so no rebase was needed. Both drift checks report nothing, lychee reports only the accepted exception, and the diff against `origin/fork/main` adds the seven `.en.md` files and changes only `AGENTS.md` and `.specmgr/` (ACC-008). The diff also carries four plan commits that are on local `fork/main` but not yet on `origin/fork/main`. PR dfch/ge-televerse-back#12 opened.

#### 2026-12-04 08:55:57.000Z - Phase 130 done

Task 130.100: `AGENTS.md` has a new "English translations (fork only)" section: the seven pairs, the source comment, the same-commit rule for fork changes, the upstream check as a copy-paste loop over `git ls-files '*.en.md'`, the fork check, lychee after each update, and the translation rules. The language rule now names the `.en.md` exception, and the API-change rule names `docs/api.en.md`. Task 130.110 (ACC-007): right after translation, the upstream check reports nothing; with the source comment of `README.en.md` (and, in a second run with the loop copied from `AGENTS.md`, `CHANGELOG.en.md`) set to `edb530e`, it lists `8e3c5be`; the fork check reports nothing on this branch, and on a throwaway local branch with one French change to `SECURITY.md` it shows that change while the upstream check stays silent. The throwaway branch was deleted and never pushed.

#### 2026-12-04 08:24:38.000Z - Phase 120 done, except Task 120.150

Task 120.100: each English file has its source comment, H1 and language line, every source commit (`b9d4b9f`) is on `upstream/opensource`, and both drift checks report nothing. Task 120.110: links point to English files and anchors; by request, link text that is a file name now shows the `.en.md` name (REQ-005 updated). Task 120.120: lychee over all English files reports only the accepted `https://…` exception, and the French-link grep finds nothing (ACC-002); the branch was pushed to the fork and GitHub renders the README.en.md diagram with the same labels and flow numbers as the local rendering (ACC-003). Task 120.130: three reviewers who had not translated the files compared each pair side by side and made 20 small fixes: wording, glossary terms (retry, assess, integration chain), straight quotes around quoted UI strings, "must not" for a prohibition, and "fluorescent" for "néon". No omissions or additions were found. ACC-004 to ACC-006 pass. Two more defects posted to dfch/ge-televerse-back#11.

#### 2026-12-04 07:27:44.000Z - Phase 110 done

All 7 files translated from upstream `b9d4b9f` (the fork had no French changes), by four agents working in parallel from one written brief, then spot-checked and committed one file per commit. Each agent ran the heading, code-block, inline-code, lychee and French-link checks on its files. Across all English files lychee reports only the known `https://…` exception (now README.en.md:603), and no English file links to a French file in Scope. The README diagram renders with the same layout and flow numbers as the French one. Review changes: the inline code `pagesAdded < nombre de pages du PDF` in docs/api.en.md stays French (REQ-003), with an English gloss next to it; "petit État" in the charter gets a gloss; "chaîne d'intégration" is "integration chain" everywhere. Glossary extended with about 35 terms and a "Literal French that stays French" section. Eight new defects posted to dfch/ge-televerse-back#11; four more were already in dfch/ge-televerse-back#4.

#### 2026-12-04 07:18:42.000Z - Phase 100 done

Glossary written at `.specmgr/feat/feat-2-docs-en/glossary.md`, with the English heading and anchor for each of the 14 French anchors used in links. Tools: lychee 0.24.2 (release binary in `~/.local/bin`) and mermaid-cli 12.2.0 (npm global). lychee builds fragments like GitHub for accents, ` : ` (double dash), `&` and parentheses: a test file with one good and one broken link for each gave 5 OK and 5 errors. On the French sources lychee reports only the known `#contacts` links and the `https://…` in a quoted log message (README.md:600), which it cannot parse and `--exclude` does not skip; ACC-002 now names that exception. mermaid-cli needs Chromium's `--no-sandbox` on this host (AppArmor blocks unprivileged user namespaces): `mmdc -p puppeteer.json` with `{"args":["--no-sandbox"]}`, used only for our own diagrams. The rendering showed a new defect: ① labels two flows, ③ is unused, and ④ is cited in the text but not drawn. Defects issue dfch/ge-televerse-back#11 opened with the known defects and that one; content drift against the code stays in dfch/ge-televerse-back#4.

#### 2026-12-04 07:03:44.000Z - Plan simplified

Each refinement pass found new problems, almost all in the drift-tracking rules, not in the translation. The plan is reduced to the translation and two git-history drift checks against `upstream/opensource`. Removed: the `covers:` lists and the skip rule, the drift-check and pair-comparison scripts, the `defects.md` file and its later publication (the defects issue is opened at the start), the throwaway-branch sync test (old ACC-008), and the FEAT rename. Broken French links now point to the right English heading in the English file. Tasks 100.120, 100.150 and 120.140 are retired; Task 100.160 is new; Task 120.150 now runs last, after Phase 130. Requirements and acceptance criteria are renumbered: REQ-010 (Mermaid) is now part of REQ-003, and old REQ-011 is now REQ-010.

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

#### 2026-12-04 07:03:44.000Z - Drift found against upstream/opensource

Supersedes "Fork commits already in a translated text are listed in the source comment". The upstream check compares the recorded commit with `upstream/opensource`, which is never rewritten, so fork commits never appear in it and no `covers:` list or skip rule is needed. French changes made in the fork are shown by a second check, the diff between `upstream/opensource` and `HEAD`, and are reviewed against the English file. The rule "French changes made in the fork update the English file in the same commit" stays.

#### 2026-12-03 17:40:11.000Z - Fork commits already in a translated text are listed in the source comment (superseded)

Superseded by "Drift found against upstream/opensource" (2026-12-04 07:03:44Z). Original decision: A translation can start from French text that contains fork commits not yet upstream. The source comment still names an upstream commit (REQ-008) and lists those fork commits after `covers:`; the drift check skips them. The ids are updated when the fork history is regrouped and removed when upstream merges the change.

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

- dfch/ge-televerse-back#12: English versions of the documentation, to `fork/main`.
