package io.app.shared;

/** Stato di un singolo esito: una richiesta può produrne più di uno. */
public enum OutcomeStatus {
    /** JSON completo e corretto, pronto per l'inoltro. */
    VALIDATED,
    /** Dati utili ma incompleti o dubbi: serve una persona. */
    NEEDS_REVIEW,
    /** Nessun dato utile, oppure errore tecnico non recuperato. */
    FAILED
}
