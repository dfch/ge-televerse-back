# Architecture description: GE-Televerse backend and FEAT feat-1-icap-antivirus

Architecture description of the whole backend, with the ICAP antivirus engine of this feature drawn in red (tag `Feat-1`). It follows the architecture requirements TXT d08f245d-03d4-4376-9cbd-b00d0dd93ed8 (viewpoints VP01 to VP07, perspectives per view, system items, principles, decisions, check of the description). One Structurizr model holds every element and relationship; the views and the text are derived from it.

**Open the site:** run `bin/build.sh` (see below), then open `static/index.html` straight from disk. No web server is needed. The site is not committed: it is generated, and it bundles third-party JavaScript.

## Structure

| Path | Content |
|------|---------|
| `workspace.dsl` | The model and its 17 views; each view names its stakeholders, viewpoints and related decisions (view properties), each element its origin, provenance and decisions. One file, checked with Structurizr `validate` (OK) |
| `site.dsl` | `workspace extends workspace.dsl`, adds the description in `docs/` (`!docs` is refused by the validator, so it stays out of `workspace.dsl`) |
| `docs/01-scope.md` ... `docs/13-description-check.md` | The description: scope and preconditions, tailored matrix, principles and decisions, system items (security target, public threat model, registers), one section per viewpoint with its perspective cells, code level, check of the whole with the missing inputs M-01 to M-15 |
| `code/*.puml` | Code level (C4 Level 4): UML class diagrams written from the source |
| `bin/build.sh` | Checks the model and builds everything below |
| `bin/adopt_svgs.py` | Stores every rendered image as an SVG document with a stable id |
| `bin/portal.py` | Builds `static/index.html` |
| `svg-ids.json` | View key to SVG document id; keeps the ids stable across rebuilds |
| `static/` | Generated, ignored by git: `diagrams/` (interactive Structurizr site) and `index.html`, which links each image to its SVG document in `docs/svg/en/` |
| `out/` | Generated, ignored by git: JSON export, PlantUML sources, the rendered images (`svg/` by the Structurizr renderer, `sequence/` and `code/` by PlantUML) and their copies with title and desc, from which the SVG documents are made |

Outside this folder, in the repository's document layout:

- `docs/dec/en/<xx>/`: 14 decisions (7 adopted principles, 7 architecture decisions). All accepted: 13 adopted from the code, DEC 8dcb4b20 (ICAP canary) after Phase 170.
- `docs/svg/en/<xx>/`: 24 svg documents (17 views, 4 sequence diagrams, 3 class diagrams); each root `desc` names the viewpoint and the related `DEC <uuid>`.

## Check and regenerate

```sh
bin/build.sh
```

It needs Docker with `structurizr/structurizr:2026.10.26-noble` and `-playwright`, a PlantUML server (`PLANTUML_URL`, default `http://127.0.0.1:8080`), and `uvx` with the Python package named in `bin/build.sh`. The view images are drawn by the Structurizr renderer from the local static site (`file://`, `--network none`). The SVG documents keep their ids (`adopt_svg` with the id from `svg-ids.json`).

Last check (2026-12-10): Structurizr `validate` answered `OK` on `workspace.dsl`; `inspect` reports only the expected "missing documentation" and "missing decisions" (the validator refuses `!docs` and `!adrs`, and Structurizr cannot read the DECs of `docs/dec/`).

## Limits

- The decisions are recorded from the existing design (origin Inferred) and accepted: 13 as adopted from the code, one after Phase 170.
- Fourteen inputs are missing from the repository (section 13.3; M-05 is resolved), among them the availability, performance and capacity targets and the applicable data protection law. They are recorded, not invented.
- The information and concurrency views use custom elements, an addition of this model; C4 has no construct for them.
