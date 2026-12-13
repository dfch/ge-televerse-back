// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.testutil;

import io.netty.handler.ssl.SslContext;
import io.netty.handler.ssl.SslContextBuilder;
import org.springframework.boot.ssl.SslBundle;
import org.springframework.boot.ssl.SslStoreBundle;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.util.List;

/**
 * Certificats de test générés à l'exécution avec le {@code keytool} du JDK :
 * aucune clé privée dans le dépôt, aucun certificat qui expire dans le dépôt,
 * aucune dépendance ajoutée (le {@code SelfSignedCertificate} de Netty est
 * déprécié au profit de netty-pkitesting).
 */
public final class TestCertificates {

    private static final String PASSWORD = "changeit";

    /** Une paire clé + certificat auto-signé. */
    public record Identity(PrivateKey key, X509Certificate certificate) {

        /** Contexte TLS serveur qui présente ce certificat. */
        public SslContext serverContext() {
            try {
                return SslContextBuilder.forServer(key, certificate).build();
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    private TestCertificates() {
    }

    /**
     * Certificat auto-signé valable pour les noms {@code san} (par exemple
     * {@code dns:localhost,ip:127.0.0.1}), généré dans {@code dir}.
     */
    public static Identity generate(Path dir, String alias, String san) {
        var keystore = dir.resolve(alias + ".p12");
        var keytool = Path.of(System.getProperty("java.home"), "bin", "keytool").toString();
        run(List.of(keytool, "-genkeypair", "-alias", alias, "-keyalg", "EC", "-groupname", "secp256r1",
                "-dname", "CN=" + alias, "-ext", "san=" + san, "-validity", "2",
                "-keystore", keystore.toString(), "-storetype", "PKCS12",
                "-storepass", PASSWORD, "-keypass", PASSWORD));
        try (InputStream in = Files.newInputStream(keystore)) {
            var ks = KeyStore.getInstance("PKCS12");
            ks.load(in, PASSWORD.toCharArray());
            return new Identity((PrivateKey) ks.getKey(alias, PASSWORD.toCharArray()),
                    (X509Certificate) ks.getCertificate(alias));
        } catch (Exception e) {
            throw new IllegalStateException("cannot read generated keystore " + keystore, e);
        }
    }

    /** Bundle SSL Spring dont le truststore contient seulement ces certificats. */
    public static SslBundle trusting(X509Certificate... certificates) {
        try {
            var trust = KeyStore.getInstance("PKCS12");
            trust.load(null, null);
            for (int i = 0; i < certificates.length; i++) {
                trust.setCertificateEntry("trusted-" + i, certificates[i]);
            }
            return SslBundle.of(SslStoreBundle.of(null, null, trust));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void run(List<String> command) {
        try {
            var process = new ProcessBuilder(command).redirectErrorStream(true).start();
            var output = new String(process.getInputStream().readAllBytes());
            if (process.waitFor() != 0) {
                throw new IllegalStateException("keytool failed: " + output);
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
