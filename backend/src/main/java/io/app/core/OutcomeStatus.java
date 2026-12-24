package io.app.core;

/**
 * Stato di un singolo esito. La Validazione produce i primi tre; gli ultimi due li segna
 * l'integrazione, perché l'inoltro si segue esito per esito. Per un nuovo tentativo un esito
 * FORWARDING_FAILED torna VALIDATED ({@link RequestService#retryForwarding}).
 */
public enum OutcomeStatus {
    /** JSON completo e corretto, pronto per l'inoltro. */
    VALIDATED,
    /** Dati utili ma incompleti o dubbi: serve una persona. */
    NEEDS_REVIEW,
    /** Nessun dato utile, oppure errore tecnico non recuperato. */
    FAILED,
    FORWARDED,
    FORWARDING_FAILED;

    /** Vero se l'esito va inviato ora. Uno fallito deve prima tornare VALIDATED. */
    public boolean canBeForwarded() {
        return this == VALIDATED;
    }
}
