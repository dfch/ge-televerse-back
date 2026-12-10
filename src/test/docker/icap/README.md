# Pile de test ICAP : c-icap + ClamAV

Pile Docker Compose pour le moteur antivirus `icap` (feat-1-icap-antivirus) :
c-icap avec le service `virus_scan` et le moteur `clamd_mod`, devant un clamd.
Elle sert au test d'intégration et à l'enregistrement des échanges rejoués par
les tests unitaires. Elle ne part pas en production : l'image et les manifestes
de production vivent dans le dépôt privé de l'État.

## Démarrer et arrêter

```bash
docker compose -f src/test/docker/icap/compose.yaml up -d --build --wait
docker compose -f src/test/docker/icap/compose.yaml down -v
```

`--wait` rend la main quand les deux conteneurs sont sains : clamd répond à
`PING` (sa base de signatures est donc chargée, ~20 s), puis c-icap détecte le
canari EICAR (voir « Sonde de c-icap »). c-icap écoute sur `127.0.0.1:1344`,
service `avscan`.

## Sonde de c-icap

La sonde (`healthcheck`) de c-icap scanne le canari EICAR avec `c-icap-client`
sur `avscan` et n'est saine que si la réponse porte `X-Infection-Found`. Le
canari est décodé à l'exécution depuis sa forme Base64 : aucun fichier EICAR
dans le dépôt. Une sonde par `OPTIONS` ne suffit pas : un c-icap sans moteur y
répond normalement.

Cette sonde met en œuvre la règle de redémarrage du contrat (voir « Ordre de
démarrage » ci-dessous). Un déploiement la reprend comme sonde *readiness*
(l'instance sans moteur sort du Service, et ne reçoit plus d'upload) et comme
sonde *liveness* (elle est redémarrée, et retrouve son moteur si clamd répond).
`depends_on` ne couvre que le premier démarrage : il ne voit pas un c-icap
redémarré plus tard alors que clamd ne répondait pas. Docker Compose, lui, ne
redémarre pas un conteneur malsain : sur cette pile, la sonde ne fait que le
signaler.

## Contenu

| Fichier | Rôle |
|---|---|
| `compose.yaml` | Deux services, `clamd` et `c-icap`, et le volume du socket clamd |
| `clamd/clamd.conf` | Socket, limites de taille, `AlertExceedsMax yes` |
| `clamd/televerse-test.ndb` | Signature de test `Televerse.Test.IcapMarker` |
| `c-icap/Dockerfile` | Image c-icap : paquets Debian d'un instantané daté de `snapshot.debian.org` |
| `c-icap/c-icap.conf`, `c-icap/virus_scan.conf`, `c-icap/clamd_mod.conf` | Configuration c-icap |
| `record-fixtures.sh` | Enregistre les échanges de `src/test/resources/fixtures/icap/` |

Versions : ClamAV 1.5.5 (image `clamav/clamav:stable` épinglée par digest,
signatures daily 28196 incluses, freshclam désactivé), c-icap 0.5.10-6.1+b2 et
c-icap-modules 0.5.7-1 (Debian trixie, instantané `20261201T000000Z`). La pile
n'est vérifiée que sur amd64 : `c-icap/c-icap.conf` désigne les modules sous
`/usr/lib/x86_64-linux-gnu/`.

## Contrat de configuration côté serveur

Sans ces réglages, un fichier peut passer sans être scanné et revenir comme
propre. Ils valent pour tout déploiement c-icap utilisé par l'application, pas
seulement pour cette pile.

- **Ordre de démarrage et redémarrage.** c-icap ne démarre qu'après une réponse
  de clamd à `PING` (`depends_on: condition: service_healthy`, premier
  démarrage seulement), et il est redémarré s'il a démarré sans clamd : c'est
  le rôle de la sonde canari (voir « Sonde de c-icap »). Un c-icap démarré sans
  clamd joignable répond `204` (propre) à tout, même à EICAR, et ce jusqu'à son
  redémarrage, alors qu'il répond normalement à `OPTIONS`. Vérifié sur cette
  pile. Son `ISTag` est alors toujours `CI0001-1B2M2Y8AsgTpgAmY7PhCfgAA` (MD5
  d'une liste de moteurs vide, calculé une fois au démarrage de c-icap) :
  l'application refuse sa première réponse propre comme une panne et refuse
  ensuite tous les uploads du pod jusqu'au prochain canari infecté, qu'une ou
  plusieurs instances soient derrière l'adresse. Un c-icap qui cesse de scanner
  d'une autre façon, que l'`ISTag` ne montre pas, n'est vu par la sonde canari
  de l'application qu'au probe suivant : avec une seule instance derrière
  l'adresse, au plus `app.antivirus.probe-interval` (30 s par défaut) plus la
  durée du probe (au plus deux fois `app.antivirus.timeout`), et seuls les
  fichiers qui tiennent dans le preview (1024 octets) passent ; avec plusieurs
  instances, cette borne ne tient pas (un canari infecté venu d'une autre
  instance rouvre les scans). L'ordre de démarrage et la sonde de c-icap sont
  donc la vraie protection, pas le canari de l'application. Si clamd tombe
  *après* le démarrage de c-icap, c-icap répond `500 Server error` et reprend
  seul quand clamd revient.
- **Socket partagé.** `clamd_mod` n'utilise jamais INSTREAM : il passe à clamd
  le descripteur du fichier temporaire de c-icap (`zFILDES`) sur un socket Unix.
  c-icap et clamd partagent donc le volume du socket ; c-icap tourne à côté de
  clamd, pas contre un service clamd distant. `StreamMaxLength` ne joue aucun
  rôle sur ce chemin.
- **Chemin de service** `avscan` : alias de
  `virus_scan?allow204=on&sizelimit=off&mode=simple` (toutes les tailles
  scannées, aucune donnée envoyée avant le verdict).
- **`virus_scan`** : `DefaultEngine clamd` (le défaut `clamav` est un autre
  module), `ScanFileTypes` avec les groupes génériques (un fichier de type non
  reconnu est scanné aussi), `PassOnError off`, `SendPercentData 0`,
  `MaxObjectSize 60M`.
- **clamd** : `MaxFileSize` et `MaxScanSize` au moins `app.limits.multipart-ceiling`
  (50 Mo), `AlertExceedsMax yes`.

## Signature de test

`clamd/televerse-test.ndb` contient la règle
`Televerse.Test.IcapMarker:0:*:<hex>`, qui détecte la chaîne
`GE-TELEVERSE-ICAP-TEST-MARKER-7f3c9a2e5b1d4068` n'importe où dans un fichier.
ClamAV la signale sous le nom `Televerse.Test.IcapMarker.UNOFFICIAL`. Elle sert
à prouver que chaque format et la fin d'un gros fichier sont scannés : EICAR
n'est détecté qu'en début de fichier (ou extrait d'une archive ou d'un PDF), pas
ajouté à la fin d'une image. Le fichier ne contient que de l'hexadécimal :
l'antivirus d'un poste de dev ne le met pas en quarantaine.

Vérifié sur cette pile (`avscan`) : EICAR → `200`, `Eicar-Test-Signature` ;
marqueur en fin de PDF, JPEG, PNG, TIFF, de fichier de type inconnu et de
fichier de 49 Mo → `200`, `Televerse.Test.IcapMarker.UNOFFICIAL` ; mêmes
fichiers sans marqueur → `204`.

## Hôte avec le paquet clamav-daemon et Docker rootless

Ubuntu installe avec `clamav-daemon` un profil AppArmor pour `/usr/sbin/clamd`.
Docker rootless ne pose pas de profil sur les conteneurs, et ce profil se
rattache alors au clamd du conteneur par le chemin du binaire, même si le
service de l'hôte est arrêté. Il refuse tout socket sous `/run` sauf
`/run/clamav/clamd.ctl`, et refuse le descripteur passé par c-icap
(« disconnected path » dans `journalctl -k`). La pile utilise donc
`/run/clamav/clamd.ctl` et lance une copie de clamd depuis `/usr/local/sbin`,
qui n'est pas rattachée. Rien ne change sur l'hôte.

## c-icap sans moteur (profil `no-engine`)

```bash
docker compose -f src/test/docker/icap/compose.yaml --profile no-engine up -d c-icap-no-engine
```

Un second c-icap, sur `127.0.0.1:1345`, démarré exprès sans clamd (volume de
socket vide) : il répond à `OPTIONS` et rend `204` pour tout, EICAR compris.
Il sert au test de la sonde canari (REQ-017) : le probe de l'application doit
le voir indisponible et refuser les uploads.

Sa sonde est celle de c-icap : elle le voit malsain (`unhealthy` dans
`docker compose ps`), ce qui est voulu. Il se démarre donc sans `--wait`, qui
échouerait sur cet état ; il répond à `OPTIONS` une seconde environ après son
démarrage. Pour la même raison, `--profile no-engine up -d --wait` sans nom de
service échoue, alors que les conteneurs tournent.

## Lancer les tests réels

```bash
docker compose -f src/test/docker/icap/compose.yaml up -d --build --wait
docker compose -f src/test/docker/icap/compose.yaml --profile no-engine up -d c-icap-no-engine
ICAP_TEST_ENDPOINT=127.0.0.1:1344 ICAP_TEST_NO_ENGINE_ENDPOINT=127.0.0.1:1345 \
  mvn test -Dicap.it.required=true
docker compose -f src/test/docker/icap/compose.yaml --profile no-engine down -v
```

Sans ces variables, les tests réels (`IcapScannerLiveTest`, `IcapNoEngineLiveTest`,
`AntivirusUploadIcapTest`) sont sautés, ce que montre le rapport Surefire. Avec `-Dicap.it.required=true`,
ils échouent au lieu d'être sautés.

## Enregistrer les échanges

```bash
src/test/docker/icap/record-fixtures.sh
```

Le script démarre la pile, enregistre chaque cas par un relais `socat`, arrête
clamd puis c-icap pour les cas de panne, et remet la pile en état. Voir
`src/test/resources/fixtures/icap/README.md`.
