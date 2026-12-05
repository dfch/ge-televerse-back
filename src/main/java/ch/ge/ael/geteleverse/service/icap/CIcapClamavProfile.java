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
