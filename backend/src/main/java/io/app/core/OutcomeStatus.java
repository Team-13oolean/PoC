package io.app.core;

/**
 * Stato di un singolo esito. La Validazione produce i primi tre; gli ultimi due li segna
 * l'integrazione, perché l'inoltro si segue esito per esito. Per un nuovo tentativo un esito
 * INOLTRO_FALLITO torna VALIDATA ({@link RequestService#retryForwarding}).
 */
public enum OutcomeStatus {
    /** JSON completo e corretto, pronto per l'inoltro. */
    VALIDATA,
    /** Dati utili ma incompleti o dubbi: serve una persona. */
    DA_VERIFICARE,
    /** Nessun dato utile, oppure errore tecnico non recuperato. */
    NON_RIUSCITA,
    INOLTRATA,
    INOLTRO_FALLITO;

    /** Vero se l'esito va inviato ora. Uno fallito deve prima tornare VALIDATA. */
    public boolean canBeForwarded() {
        return this == VALIDATA;
    }
}
