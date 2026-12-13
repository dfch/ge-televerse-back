---
classification: null
created: '2026-12-10T22:54:21.663+01:00'
id: 770da94e-6531-40c9-8f20-718532343d8d
status: draft
type: txt
updated: '2026-12-13T19:37:53.540+01:00'
version: 1.0.0
---

# Pull request amont : moteur antivirus ICAP (brouillon)

Brouillon de la pull request de la FEAT feat-1-icap-antivirus vers le dépôt de GE. Ce texte français est celui qui est envoyé à GE ; la version anglaise (TXT 770da94e-6531-40c9-8f20-718532343d8d) sert à la relecture et doit dire la même chose.

- Dépôt cible : `republique-et-canton-de-geneve/ge-televerse-back`, branche `opensource` (le dépôt public n'a pas de branche `develop`).
- Branche source : `dfch/ge-televerse-back:feat-1-icap-antivirus-upstream` (4 commits sur `opensource`@ce70536).

## Titre de la pull request

feat(antivirus): moteur ICAP (RFC 3507) au choix de clamd

## Corps de la pull request

Closes #1

### Résumé

Aujourd'hui, le backend scanne les uploads avec clamd seulement. Cette PR ajoute une seconde possibilité : scanner par un serveur ICAP (RFC 3507), par exemple c-icap devant ClamAV. Le moteur se choisit par `app.antivirus.engine`. La valeur par défaut reste `clamd` : les déploiements existants n'ont rien à changer.

Changements dans le code :

- `AntivirusService` garde les règles communes aux deux moteurs : fail-mode, délai de scan, métriques et sonde. Le protocole passe derrière une nouvelle interface, `MalwareScanner`, avec deux implémentations : `ClamdScanner` (le comportement actuel) et `IcapScanner`.
- Le client ICAP est non bloquant et utilise Reactor Netty, déjà dans le classpath. Il n'y a pas de nouvelle dépendance. Il envoie `RESPMOD` avec un preview et `Allow: 204`, et ouvre une connexion par scan. TLS est optionnel ; activé, le client vérifie le certificat contre le bundle SSL et vérifie le nom d'hôte.

### Risques

Le risque principal d'ICAP est le suivant : quand un serveur ICAP ne scanne pas un fichier, il répond en général « propre ». La plus grande partie du code de cette PR sert à détecter ce cas. Les risques qui restent :

1. **Un serveur ICAP mal configuré laisse passer des fichiers sans scan.** Exemples : un type de fichier absent de `ScanFileTypes`, une limite de taille inférieure au plafond d'upload, c-icap démarré avant clamd, `PassOnError on`. Le backend ne peut pas voir la plupart de ces cas de l'extérieur. La protection est le contrat côté serveur ci-dessous. Le backend vérifie aussi ce qu'il peut : chaque sonde scanne la chaîne EICAR et exige une infection, et avec c-icap il refuse une réponse propre d'un c-icap sans moteur (`ISTag` connu) et un `204` rendu juste après le preview sans `100 Continue`.
2. **Un serveur qui cesse de scanner n'est détecté qu'à la sonde suivante.** Avec une seule instance derrière l'adresse, les fichiers jusqu'à la taille du preview (1024 octets pour c-icap) peuvent passer sans scan pendant au plus `app.antivirus.probe-interval` (30 s par défaut) plus la durée de la sonde (au plus 2 × `app.antivirus.timeout`). Avec plusieurs instances derrière une même adresse, il n'y a pas de telle limite : une sonde qui atteint une instance saine fait de nouveau accepter les scans par le pod, aussi ceux de l'instance défaillante. Seule la sonde readiness et liveness du contrat protège alors, car elle retire l'instance défaillante.
3. **Avec `fail-mode: open`, ces contrôles ne bloquent pas.** Chaque contrôle ci-dessus signale une panne technique. En mode `open`, une panne technique veut dire que l'upload est accepté sans scan. Avec ICAP, garder `fail-mode: closed` (le défaut en production).
4. **Les contrôles peuvent arrêter tous les uploads d'un pod.** Après un canari propre, ou une réponse propre d'un c-icap sans moteur, le pod refuse tout upload par `503 ANTIVIRUS_UNAVAILABLE` jusqu'à ce qu'une sonde obtienne de nouveau un canari infecté. Un pod démarré pendant que le serveur ICAP est en panne refuse les uploads jusqu'à sa première sonde réussie. C'est voulu (échec fermé), mais pour les usagers c'est une panne. Alerter quand `televerse.av.available` reste à 0.
5. **Le canari apparaît comme une infection dans les journaux du serveur ICAP**, une fois par pod et par `probe-interval`. Les alertes sur ces journaux doivent l'ignorer, sinon elles se déclenchent en permanence.
6. **Un seul serveur ICAP est pris en charge.** Le seul profil est `c-icap-clamav`, testé avec c-icap 0.5.10, c-icap-modules 0.5.7 et ClamAV 1.5. Les contrôles de l'`ISTag` et du `100 Continue` sont propres à c-icap. Les autres serveurs ICAP ne sont pas pris en charge.
7. **Les tests contre un vrai serveur ICAP demandent Docker et ne tournent pas en CI.** Dans un `mvn test` normal, ils sont sautés : une régression sur ce chemin n'est vue que par quelqu'un qui démarre la pile de test (commandes ci-dessous).
8. **Le chemin clamd change aussi.** clamd est le moteur par défaut : chaque déploiement utilise donc le nouveau `ClamdScanner`. Les tests clamd existants tournent sans changement contre lui. Il y a aussi un nouveau message : si `app.antivirus.max-stream-size` est inférieure à `app.limits.multipart-ceiling`, le backend journalise maintenant une ERROR au démarrage (il démarre quand même). Ce réglage fait tronquer les gros fichiers par clamd ; le message peut donc apparaître sur un déploiement qui a déjà ce problème.
9. **Pas de pool de connexions.** Chaque scan ouvre une nouvelle connexion, et avec TLS une nouvelle négociation. Cela n'a pas été mesuré en charge.

### Contrat côté serveur ICAP

Le serveur ICAP doit suivre cette configuration. Elle est décrite dans le README (section Antivirus) et dans `src/test/docker/icap/README.md`.

- c-icap démarre après clamd, et redémarre si clamd n'était pas là à son démarrage.
- Une sonde readiness et liveness scanne le canari EICAR et exige une infection. Une requête `OPTIONS` ne suffit pas.
- c-icap et clamd partagent le socket de clamd.
- Chemin `avscan` sans limite de taille.
- `ScanFileTypes` couvre tous les formats.
- `PassOnError off`.
- clamd : `MaxFileSize` et `MaxScanSize` au moins égaux au plafond d'upload, avec `AlertExceedsMax yes`.

### Impact sur le contrat d'API, la configuration et les métriques

- API : aucun changement. Mêmes routes, mêmes codes d'erreur (`422 INFECTED_FILE`, `503 ANTIVIRUS_UNAVAILABLE`).
- Configuration : nouvelles propriétés `app.antivirus.engine` (`clamd` par défaut) et `app.antivirus.icap.*` (hôte, port `1344`, chemin `avscan`, TLS, bundle SSL, profil `c-icap-clamav`). Variables d'environnement : `ANTIVIRUS_ENGINE`, `ANTIVIRUS_ICAP_HOST`, `ANTIVIRUS_ICAP_PORT`, `ANTIVIRUS_ICAP_SERVICE`, `ANTIVIRUS_ICAP_TLS`. Une valeur inconnue de `engine` arrête le démarrage.
- Métriques : les noms et étiquettes de `televerse.av.*` ne changent pas. Avec ICAP, la jauge `televerse.av.available` vaut aussi 0 quand le canari revient propre.

### Tests

- Les tests unitaires tournent contre un faux serveur ICAP. Il rejoue des échanges enregistrés sur c-icap 0.5.10, c-icap-modules 0.5.7 et ClamAV 1.5.
- Les tests réels tournent contre la pile de `src/test/docker/icap/` : c-icap avec et sans moteur, et ClamAV. Les fichiers de test portent une signature de test, pas EICAR. Sans `ICAP_TEST_ENDPOINT`, ces tests sont sautés ; avec `-Dicap.it.required=true`, ils échouent à la place.
- Suite complète sur cette branche, avec la pile et `-Dicap.it.required=true` : 727 tests, 0 échec, 0 ignoré. Les trois classes de tests réels ont tourné. `mvn dependency:tree` est inchangé.

```bash
docker compose -f src/test/docker/icap/compose.yaml up -d --build --wait
docker compose -f src/test/docker/icap/compose.yaml --profile no-engine up -d c-icap-no-engine
ICAP_TEST_ENDPOINT=127.0.0.1:1344 ICAP_TEST_NO_ENGINE_ENDPOINT=127.0.0.1:1345 mvn test -Dicap.it.required=true
docker compose -f src/test/docker/icap/compose.yaml --profile no-engine down -v
```

### Contenu de la PR

Quatre commits, que l'on peut relire chacun seul :

1. `feat(antivirus)` : le code, et le test existant `AntivirusServiceTest` adapté (28 fichiers). Ce commit compile et passe ses tests seul.
2. `test(antivirus)` : les nouveaux tests, les échanges enregistrés et la pile de test (58 fichiers).
3. `docs(antivirus)` : README, SECURITY, CHANGELOG, `docs/api.md`.
4. `docs(specmgr)` : le plan de la fonctionnalité et une description d'architecture du backend, dans `.specmgr/`, `docs/dec/`, `docs/svg/` et `docs/txt/`. Ce sont des documents de travail. Le code y renvoie par des identifiants (`REQ-…`, `ACC-…`). Les 24 diagrammes de `docs/svg/` (vues C4, diagrammes de séquence et de classes) sont générés à partir du modèle d'architecture ; si vous n'en voulez pas, ils peuvent être retirés. Deux petits scripts accompagnent le plan : l'un contrôle les outils de build (Maven sur Java 21, `gs`, Docker), l'autre est un client ICAP brut qui affiche chaque ligne de statut ICAP d'un `RESPMOD`, pour vérifier sur votre propre c-icap qu'il répond `100 Continue` avant de juger un gros fichier. Le code n'a pas besoin de ce commit : si vous ne souhaitez pas ces documents dans le dépôt, retirez-le.

Les fichiers de code que cette PR ajoute commencent par un court en-tête SPDX : la ligne de copyright et `SPDX-License-Identifier: Apache-2.0`. Les 12 fichiers existants qu'elle modifie reçoivent le même en-tête, avec `État de Genève` (comme dans `NOTICE`) comme premier titulaire du copyright. Le reste du dépôt n'a pas de tels en-têtes ; si vous préférez n'en avoir aucun, ils peuvent être retirés.

## Points à relire (hors de la pull request)

1. Réglé : « Closes #1 » (le mot-clé reste en anglais pour que GitHub le reconnaisse). GitHub ferme l'issue seulement quand GE fusionne la pull request dans `opensource`, sa branche par défaut (décision de l'utilisateur du 2026-12-13).
2. Réglé : le site Structurizr généré (`arch/static/`, 26 fichiers, 54 000 lignes, avec du JavaScript de tiers comme JointJS sous MPL-2.0) n'est pas dans la pull request ; `bin/build.sh` le reconstruit, et la copie amont l'ignore. Le commit 4 a maintenant 82 fichiers et environ 7 900 lignes. Le corps dit toujours qu'il peut être retiré.
3. Réglé : la pull request, ses commits et leurs fichiers ne mentionnent ni agents, ni LLM, ni SpecMgr (décision de l'utilisateur du 2026-12-13). Texte seulement : le dossier `.specmgr/`, le bloc de métadonnées des fichiers SVG, le script d'import des SVG et la portée de commit `docs(specmgr)` restent. Le plan nomme toujours le fork et ses issues.
4. Réglé : le test adapté `AntivirusServiceTest` passe du commit 2 au commit 1, si bien que chaque commit compile et passe ses tests (commit 1 seul : 484 tests, 0 échec ; les quatre : 727). L'arbre final ne change pas (décision de l'utilisateur du 2026-12-13).
5. Réglé : les constats transmis en privé ne sont ni dans la pull request ni dans ses commits. Cinq passages du plan et de la description d'architecture qui renvoyaient à un tel constat, ou disaient qu'un registre privé existe, sont retirés, ici et dans le fork ; leur texte est conservé dans le modèle de menaces privé. Le risque 1 ne cite les erreurs de configuration qu'en termes généraux.
6. Réglé : le corps ne mentionne aucun environnement de production (décision de l'utilisateur du 2026-12-13).
7. Réglé : le commit 4 contient `arch/bin/` (les scripts qui construisent le site d'architecture) et deux des trois scripts du `bin/` de la fonctionnalité, le script de contrôle et le client ICAP brut. Le script d'installation reste dans le fork (décisions du plan, 2026-12-12 07:40).

## Mises à jour

<!-- Newest entry first -- prepend new entries directly below this comment. -->

### 2026-12-13 14:13:00.000Z - En-têtes SPDX

Le corps dit que les fichiers de code ajoutés portent un en-tête SPDX et que les 12 fichiers modifiés de GE portent le même en-tête, avec `État de Genève` en premier. Même contenu que la version anglaise.

### 2026-12-13 13:41:00.000Z - Aucune mention d'agents, de LLM ou de SpecMgr

Le corps ne nomme plus specmgr dans l'élément du commit 4. Point à relire 3 réglé. Même contenu que la version anglaise.

### 2026-12-12 07:41:00.000Z - Deux scripts du plan dans le commit 4

Le commit 4 contient maintenant le script de contrôle et le client ICAP brut du `bin/` de la fonctionnalité (108 fichiers). Le corps dit à quoi ils servent. Point à relire 7 réglé. Même contenu que la version anglaise.

### 2026-12-11 06:21:00.000Z - Corps réécrit, section des risques ajoutée

Corps réécrit en phrases plus courtes. Nouvelle section « Risques » avec neuf risques, tirés du README de la branche et du plan : serveur mal configuré, délai de détection (aussi avec plusieurs instances), `fail-mode: open`, panne d'un pod, canari dans les journaux du serveur, c-icap seulement, tests réels hors CI, chemin clamd, pas de pool de connexions. Contrat côté serveur en liste, complété par le redémarrage de c-icap et `PassOnError off`. « Limites connues » fusionné dans « Risques ». Points à relire 5 à 7 ajoutés. Même contenu que la version anglaise.

### 2026-12-11 05:28:00.000Z - Aligné sur la version anglaise

La version anglaise renvoie désormais à cette variante française au lieu du fichier provisoire ; le texte français ne change pas.

### 2026-12-10 21:54:00.000Z - Créé

Brouillon de la pull request amont (tâche 150.130 de la FEAT feat-1-icap-antivirus), texte français envoyé à GE ; la version anglaise sert à la relecture.
