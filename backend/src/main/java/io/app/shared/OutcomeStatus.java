package io.app.shared;

/** Stato di un singolo esito: una richiesta può produrne più di uno. */
public enum OutcomeStatus {
    /** JSON completo e corretto, pronto per l'inoltro. */
    VALIDATA,
    /** Dati utili ma incompleti o dubbi: serve una persona. */
    DA_VERIFICARE,
    /** Nessun dato utile, oppure errore tecnico non recuperato. */
    NON_RIUSCITA
}
