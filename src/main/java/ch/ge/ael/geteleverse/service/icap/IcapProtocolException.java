// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.service.icap;

/**
 * Réponse ICAP illisible, trop grande ou inattendue : panne technique, traitée
 * par le fail-mode comme un serveur injoignable. Le message est déjà nettoyé.
 */
public class IcapProtocolException extends RuntimeException {

    public IcapProtocolException(String message) {
        super(IcapText.clean(message));
    }
}
