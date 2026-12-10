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
| chaîne d'intégration | integration chain | Not "pipeline": the French text uses "pipeline" next to it. |
| découpe, découpage (PDF) | splitting | |
| fusion, fusionner | merge | |
| édition (de page), retouche | edit, image edit | |
| réordonnancement, réordonner | reordering, reorder | |
| annulation (undo) | undo | |
| application hôte, page hôte | host application, host page | |
| formulaire métier | business form | |
| parcours (principal, secondaire) | (main, secondary) journey | |
| poste | workstation | |
| prise en main mobile | mobile handover | |
| sonde | probe | |
| repli | fallback | |
| garde-fou | safeguard | |
| en vol | in flight | |
| bail de finalisation | finalization lease | |
| rejeu, rejouer | retry | "Replay" only for a security replay of a request (docs/api.md:42); "repeats" for a periodic PING (README.md:119). |
| qualifier, qualification (un signalement, un constat) | assess, assessment | Not "qualify". |
| éclairage néon | fluorescent lighting | Not "neon". |
| défaut de cache | cache miss | |
| reprise de session | session resumption | |
| sous-processus | subprocess | |
| réplica | replica | |
| moteur (antivirus) | engine | `app.antivirus.engine`: `clamd`, `icap`. |
| sonde canari | canary probe | The EICAR scan of each ICAP probe (feat-1-icap-antivirus REQ-017). |
| correction de perspective | perspective correction | |
| dominante colorée | color cast | |
| liste blanche | allowlist | |
| montée de version | version upgrade, upgrade | |
| surcharge (version, propriété du BOM) | override | |
| constat (NexusIQ, AppSec) | finding | |
| dérogation | waiver | |
| divulgation coordonnée | coordinated disclosure | |
| nomenclature logicielle | software bill of materials | |
| test d'intrusion | penetration test | |
| bouchonner | stub | |
| qui fait foi | authoritative | |
| petit État | "petit État" (the core cantonal administration) | Kept in French with a gloss. |
| Mo, Go, Ko | MB, GB, KB | In prose; inline code stays as is. |

## Literal French that stays French

UI labels, log messages and error messages quoted from the application stay French, with straight double quotes instead of « » (for example "Annuler tout", "Terminé", "Recadrage appliqué"). Inline code stays byte-identical even when it contains French words (`pagesAdded < nombre de pages du PDF`, `clé=valeur`, `suffixe d'hôte → profil de taille`). Mermaid `%%` comments stay French; they do not render.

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
| README | `#antivirus` | Antivirus | `#antivirus` (was `#antivirus-clamav` before feat-1-icap-antivirus) |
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
