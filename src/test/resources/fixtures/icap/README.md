# Échanges ICAP enregistrés

Échanges réels entre `c-icap-client` et c-icap, rejoués par le faux serveur des
tests unitaires (`FakeIcapServer`) : si le client et le faux serveur étaient
écrits par la même personne d'après la même lecture de la RFC 3507, une erreur
de lecture serait dans les deux et les tests passeraient quand même
(feat-1-icap-antivirus, ACC-016).

## Origine

- Pile : `src/test/docker/icap/` (ClamAV 1.5.5, daily 28196 ; c-icap
  0.5.10-6.1+b2 ; c-icap-modules 0.5.7-1).
- Commande : `src/test/docker/icap/record-fixtures.sh`, enregistré le 2026-12-04 ;
  `no-engine-infected-continue` le 2026-12-05, par la même commande. Le script
  réenregistre tous les cas, avec d'autres `Date` et `ISTag` : pour ajouter un
  cas, garder ses deux fichiers et restaurer les autres (`git checkout`).
- Chaque cas est une connexion relayée par `socat -r <cas>.request.bin -R
  <cas>.response.bin` : les octets bruts de chaque sens, sans retouche.
- Aucun EICAR : les cas infectés envoient le marqueur de la signature de test
  `Televerse.Test.IcapMarker` (voir le README de la pile).

`c-icap-client` envoie d'abord un `OPTIONS` sur la même connexion : chaque
fichier commence donc par cet échange, puis le `RESPMOD`. Les requêtes sont
celles de `c-icap-client`, pas de l'application (pas de `req-hdr`) ; ce sont les
réponses du serveur qui servent au faux serveur. Le corps des requêtes sert de
référence au découpage de l'application : pour le même fichier, elle envoie les
mêmes octets, preview, chunks, `0; ieof` et chunk final (`IcapRecordedRequestTest`).
`FakeIcapServer` découpe les réponses sans le lecteur de l'application.

## Cas

| Cas | Fichier envoyé | Réponse au `RESPMOD` |
|---|---|---|
| `options` | aucun (`OPTIONS` seul) | `200 OK`, `Preview: 1024`, `Transfer-Preview: *`, `Options-TTL: 3600`, `ISTag` |
| `clean-ieof` | 17 octets, tout dans le preview, `0; ieof` | `204 Unmodified` |
| `clean-continue` | 3 409 octets, preview de 1024 | `100 Continue`, puis `204 Unmodified` |
| `infected-ieof` | 66 octets avec le marqueur, `0; ieof` | `200 OK`, `X-Infection-Found: …Threat=Televerse.Test.IcapMarker.UNOFFICIAL;`, `X-Violations-Found` replié sur plusieurs lignes, HTTP encapsulé `403 Forbidden` et page HTML en chunks |
| `infected-continue` | 3 455 octets, marqueur en fin | `100 Continue`, puis comme `infected-ieof` |
| `engine-down-ieof` | 17 octets ; clamd arrêté pendant que c-icap tourne | `500 Server error`, `Connection: close` |
| `engine-down-continue` | 3 409 octets ; clamd arrêté | `100 Continue`, puis `500 Server error`, `Connection: close` |
| `no-engine-infected-ieof` | 66 octets avec le marqueur ; c-icap démarré sans clamd | `204 Unmodified` : fichier infecté vu comme propre, et `ISTag` différent de celui des autres cas |
| `no-engine-infected-continue` | 3 455 octets, marqueur en fin ; c-icap démarré sans clamd | `204 Unmodified` dès le preview, sans `100 Continue` : c-icap ne demande pas la suite du fichier, et `c-icap-client` ne l'envoie pas (la requête s'arrête au chunk final du preview) |

## Particularités utiles pour le client

- Avec son moteur, c-icap répond `100 Continue` au preview d'un fichier plus
  grand que le preview, propre ou infecté, avant tout verdict ; sans moteur, il
  répond `204` dès le preview. Un `204` sans `100 Continue` pour un tel fichier
  est donc la marque d'un c-icap qui n'a pas lu le fichier.
- Le corps de la page de blocage contient deux octets nuls à la fin de son
  chunk ; ils sont comptés dans la taille du chunk. Le chunk final est bien
  `0\r\n\r\n`.
- `X-Violations-Found` est replié : les lignes de continuation commencent par
  une tabulation.
- Les en-têtes `Date`, `Via` (nom du conteneur) et `ISTag` changent d'un
  enregistrement à l'autre ; un test ne doit pas en dépendre, sauf pour comparer
  deux `ISTag` d'un même fichier.
