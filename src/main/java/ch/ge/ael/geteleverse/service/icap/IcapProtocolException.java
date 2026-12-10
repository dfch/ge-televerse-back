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
