// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.service.icap;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Profil c-icap, service {@code virus_scan}, moteur {@code clamd_mod}.
 *
 * <p>En-têtes envoyés par c-icap-modules 0.5.7 sur un fichier infecté
 * (enregistrés dans {@code src/test/resources/fixtures/icap/}) :</p>
 * <pre>
 * X-Infection-Found: Type=0; Resolution=2; Threat=Televerse.Test.IcapMarker.UNOFFICIAL;
 * X-Violations-Found: 1
 * 	-
 * 	Televerse.Test.IcapMarker.UNOFFICIAL
 * 	0
 * 	0
 * </pre>
 * <p>{@code X-Violations-Found} est replié : un nombre, puis quatre lignes par
 * violation (nom de fichier, menace, identifiant, disposition). {@code X-Virus-ID}
 * (un nom) est accepté aussi, pour d'autres configurations de c-icap.</p>
 */
public final class CIcapClamavProfile implements IcapVendorProfile {

    private static final Pattern THREAT = Pattern.compile("(?:^|;)\\s*Threat=([^;]*)");

    /**
     * {@code ISTag} d'un c-icap dont {@code virus_scan} n'a aucun moteur. c-icap-modules
     * le calcule une seule fois, au démarrage de c-icap : {@code CI0001-} puis le MD5 en
     * Base64 des chaînes de version de ses moteurs. Sans moteur (clamd injoignable au
     * démarrage), c'est le MD5 d'une chaîne vide, toujours le même, quelles que soient
     * la version de ClamAV et celle des signatures. Vérifié sur la pile de test.
     * Un c-icap avec moteur a un autre {@code ISTag}, qui change avec la version de la
     * base daily à son démarrage (pas à un rechargement) : c'est pourquoi seul celui-ci
     * est refusé, et non tout {@code ISTag} différent du dernier canari.
     */
    static final String NO_ENGINE_ISTAG = "CI0001-1B2M2Y8AsgTpgAmY7PhCfgAA";

    @Override
    public List<String> infectionHeaders() {
        return List.of("X-Infection-Found", "X-Violations-Found", "X-Virus-ID");
    }

    @Override
    public List<String> signatures(IcapHeaders headers) {
        var out = new LinkedHashSet<String>();
        for (var value : headers.all("X-Infection-Found")) {
            var m = THREAT.matcher(String.join(" ", value));
            while (m.find()) {
                addIfPresent(out, m.group(1));
            }
        }
        for (var lines : headers.all("X-Violations-Found")) {
            out.addAll(violations(lines));
        }
        for (var value : headers.all("X-Virus-ID")) {
            addIfPresent(out, String.join(" ", value));
        }
        return new ArrayList<>(out);
    }

    /**
     * Avec le chemin {@code avscan} du contrat ({@code mode=simple}, tous les
     * groupes de types scannés), {@code virus_scan} ne décide rien d'après le
     * preview : il répond {@code 100 Continue}, lit tout le fichier, puis le
     * passe au moteur. Vérifié sur la pile de test pour PDF, JPEG, PNG, TIFF et
     * des types non reconnus, propres et infectés. Démarré sans moteur, il
     * répond {@code 204} dès le preview (« Antivirus engine is not available,
     * allow 204 », échange enregistré {@code no-engine-infected-continue}) : le
     * fichier n'a pas été scanné.
     */
    @Override
    public boolean readsWholeFileBeforeClean() {
        return true;
    }

    /**
     * Un c-icap sans moteur répond {@code 204} à tout, sous l'{@code ISTag} de
     * {@link #NO_ENGINE_ISTAG} (constat R2-1 de la seconde revue : derrière une même
     * adresse, une telle instance passerait entre deux canaris infectés). Ne détecte
     * pas les autres façons de ne pas scanner (type de fichier non retenu, taille).
     */
    @Override
    public boolean withoutEngine(String istag) {
        if (istag == null) {
            return false;
        }
        var value = istag.strip();
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            value = value.substring(1, value.length() - 1);
        }
        return value.equals(NO_ENGINE_ISTAG);
    }

    /** Menaces d'un {@code X-Violations-Found} : la 2e ligne de chaque groupe de quatre. */
    private static List<String> violations(List<String> lines) {
        var out = new ArrayList<String>();
        if (lines.isEmpty() || !lines.getFirst().strip().matches("\\d{1,4}")) {
            return out;
        }
        int count = Integer.parseInt(lines.getFirst().strip());
        for (int i = 0; i < count; i++) {
            int threatLine = 1 + i * 4 + 1;
            if (threatLine >= lines.size()) {
                break;
            }
            var threat = lines.get(threatLine).strip();
            if (!threat.isEmpty() && !threat.equals("-")) {
                out.add(threat);
            }
        }
        return out;
    }

    private static void addIfPresent(LinkedHashSet<String> out, String value) {
        var v = value.strip();
        if (!v.isEmpty()) {
            out.add(v);
        }
    }
}
