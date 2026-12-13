// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.service;

/**
 * Résultat d'un probe de disponibilité du moteur antivirus.
 *
 * @param available {@code true} si le moteur a répondu dans le délai
 */
public record ProbeResult(boolean available) {

    public static final ProbeResult UP = new ProbeResult(true);
    public static final ProbeResult DOWN = new ProbeResult(false);
}
