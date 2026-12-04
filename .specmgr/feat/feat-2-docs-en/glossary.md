# Glossary for feat-2-docs-en

Working note for the English translations (Task 100.110). It stays in the fork. Add new terms as they come up during translation.

## Terms

| French | English | Note |
|---|---|---|
| téléverser, téléversement | upload | Also the product name GE-Televerse, which does not change. |
| usager, utilisateur | user | Both words map to "user". |
| session | session | |
| jeton | token | |
| origine (profils de taille par origine) | origin (size profiles by origin) | |
| émetteur, originator | originator | Keep `originator` where the French text uses the code term. |
| profil de taille | size profile | |
| plafond | ceiling | As in `app.limits.multipart-ceiling`. |
| quota | quota | |
| finaliser, finalisation | finalize, finalization | US spelling throughout. |
| aperçu | preview | |
| vignette | thumbnail | |
| redresser, redressement | deskew | Endpoint `/deskew`. |
| recadrer, recadrage | crop | Endpoint `/crop`. |
| balance des blancs | white balance | Endpoint `/white-balance`. |
| rotation, pivoter | rotation, rotate | |
| tri, ordre des pages | reordering, page order | |
| verrou | lock | |
| fail-mode | fail-mode | Configuration term, unchanged. |
| mode dégradé | degraded mode | |
| déploiement | deployment | |
| correctif | fix (security fix, patch) | "correctif de sécurité": "security fix". |
| livraison | delivery, release | Depends on context: SECURITY.md "Livraison" is "Delivery". |
| l'État de Genève, le canton | the State of Geneva, the canton | "Canton" stays, lower case unless it starts a name. |
| charte open source | open source charter | |
| gouvernance | governance | |
| dépôt | repository | |
| contributeur externe | external contributor | |
| revue | review | |

## Spelling and style

- US English (`finalize`, `behavior`, `license` as noun and verb).
- Keep `Non publié`, `Ajouté`, `Modifié`, `Corrigé`, `Sécurité` in French where CONTRIBUTING.md quotes them as instructions (REQ-003). CHANGELOG.en.md headings use `Unreleased`, `Added`, `Changed`, `Fixed`, `Security` (REQ-007).
- Commit-message examples stay French.

## Anchors used in links

French headings that are link targets, their English heading and the English anchor. GitHub builds an anchor from the heading text: lower case, punctuation removed, each space becomes `-`.

| File | French anchor | English heading | English anchor |
|---|---|---|---|
| README | `#principe` | How it works | `#how-it-works` |
| README | `#créer-une-session` | Create a session | `#create-a-session` |
| README | `#distribution-multi-pods` | Multi-pod distribution | `#multi-pod-distribution` |
| README | `#antivirus-clamav` | Antivirus (ClamAV) | `#antivirus-clamav` (changes with feat-1-icap-antivirus) |
| README | `#profils-de-taille-par-origine` | Size profiles by origin | `#size-profiles-by-origin` |
| README | `#déploiement` | Deployment | `#deployment` |
| README | `#structure-du-projet` | Project structure | `#project-structure` |
| README | `#contacts` (broken, see defects issue) | Contact & Support | `#contact--support` |
| docs/api | `#conflits-de-session` | Session conflicts | `#session-conflicts` |
| CONTRIBUTING | `#conventions-de-code` | Code conventions | `#code-conventions` |
| CONTRIBUTING | `#contraintes-de-build-pour-les-contributeurs-externes` | Build constraints for external contributors | `#build-constraints-for-external-contributors` |
| CONTRIBUTING | `#où-vit-la-chaîne-de-build` | Where the build chain lives | `#where-the-build-chain-lives` |
| SECURITY | `#signaler-une-vulnérabilité` | Reporting a vulnerability | `#reporting-a-vulnerability` |
| SECURITY | `#analyse-de-sécurité--sast-sca-sbom` | Security analysis: SAST, SCA, SBOM | `#security-analysis-sast-sca-sbom` |

Links that use these anchors (from `grep -noE '\]\([^)]*#[^)]*\)'` over the files in Scope, at upstream `b9d4b9f`):

- README.md:19, :179, :200, :282, :302, :504, :546, :668
- docs/api.md:240, :269, :292, :321, :347, :378
- CONTRIBUTING.md:9, :37, :78, :180, :204, :240
- SECURITY.md:75, :90, :107, :153, :163
