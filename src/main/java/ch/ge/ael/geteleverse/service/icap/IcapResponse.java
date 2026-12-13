// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.service.icap;

/**
 * Une réponse ICAP lue entièrement (ou jusqu'à la fermeture de la connexion).
 *
 * @param status          statut ICAP ({@code 100}, {@code 200}, {@code 204}, ...)
 * @param headers         en-têtes ICAP
 * @param httpStatus      statut de l'en-tête HTTP de réponse encapsulé ({@code res-hdr}),
 *                        ou {@code null} s'il n'y en a pas
 * @param bodyComplete    {@code true} si la réponse n'a pas de corps, ou si son corps
 *                        chunké s'est terminé par le chunk de taille zéro ; {@code false}
 *                        si la connexion s'est fermée avant, ou si la réponse a été
 *                        retenue dès ses en-têtes ICAP
 *                        ({@link IcapResponseParser#forOneRequest(java.util.function.Predicate)})
 */
public record IcapResponse(int status, IcapHeaders headers, Integer httpStatus, boolean bodyComplete) {
}
