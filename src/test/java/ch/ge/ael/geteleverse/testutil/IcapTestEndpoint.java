// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.testutil;

import org.junit.jupiter.api.Assumptions;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * Serveur ICAP réel des tests d'intégration : la pile de
 * {@code src/test/docker/icap/}, désignée par la variable d'environnement
 * {@code ICAP_TEST_ENDPOINT} ({@code hôte:port}, par exemple {@code 127.0.0.1:1344}).
 *
 * <p>Sans variable ou sans serveur qui répond, le test est sauté par une
 * hypothèse JUnit, visible dans le rapport Surefire. Un run sauté ne prouve
 * rien et le dépôt n'a pas de CI : avec {@code -Dicap.it.required=true}, le
 * test échoue au lieu d'être sauté (feat-1-icap-antivirus ACC-017).</p>
 */
public final class IcapTestEndpoint {

    public static final String ENV = "ICAP_TEST_ENDPOINT";
    public static final String REQUIRED = "icap.it.required";

    private IcapTestEndpoint() {
    }

    public record Endpoint(String host, int port) {
    }

    /**
     * Le serveur ICAP de test, ou saute (ou fait échouer, si requis) le test appelant.
     */
    public static Endpoint require() {
        return require(ENV);
    }

    /**
     * Le serveur ICAP désigné par la variable {@code env}, par exemple
     * {@code ICAP_TEST_NO_ENGINE_ENDPOINT} pour le c-icap démarré sans moteur.
     */
    public static Endpoint require(String env) {
        var value = System.getenv(env);
        String problem = null;
        Endpoint endpoint = null;
        if (value == null || value.isBlank()) {
            problem = env + " is not set";
        } else {
            int colon = value.lastIndexOf(':');
            if (colon <= 0 || !value.substring(colon + 1).matches("\\d{1,5}")) {
                problem = env + " is not host:port: " + value;
            } else {
                endpoint = new Endpoint(value.substring(0, colon), Integer.parseInt(value.substring(colon + 1)));
                try (var socket = new Socket()) {
                    socket.connect(new InetSocketAddress(endpoint.host(), endpoint.port()), 2000);
                } catch (IOException e) {
                    problem = "no ICAP server at " + value + ": " + e.getMessage();
                }
            }
        }
        if (problem != null) {
            if (Boolean.getBoolean(REQUIRED)) {
                throw new AssertionError(problem + " (and -D" + REQUIRED + "=true)");
            }
            Assumptions.abort(problem + "; start src/test/docker/icap/ and set " + env);
        }
        return endpoint;
    }
}
