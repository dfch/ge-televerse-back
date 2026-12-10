// SPDX-FileCopyrightText: État de Genève
// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.controller;

/**
 * Levée par {@code AntivirusService.scan} quand le moteur antivirus est injoignable,
 * a timeout, a renvoyé une erreur protocole ou, en ICAP, ne scanne pas (sonde
 * canari vue propre) — uniquement si
 * {@code app.antivirus.fail-mode=closed} (défaut prod). Traduite par
 * {@code GlobalExceptionHandler} en {@code 503 ANTIVIRUS_UNAVAILABLE} avec
 * un {@code Retry-After} indicatif. Le front la traite comme un échec
 * temporaire retryable (équivalent à {@code UPLOAD_BUSY}).
 */
public class AntivirusUnavailableException extends RuntimeException {

    public AntivirusUnavailableException(Throwable cause) {
        super("Antivirus scan unavailable: " + (cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName()), cause);
    }
}
