package io.app.core;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Unico punto di accesso alle richieste per tutti i moduli.
 *
 * <p>Ogni metodo {@code mark...} salva il risultato e cambia lo stato in un'unica transazione.
 * L'eventuale evento raggiunge i moduli solo dopo il salvataggio. Tutti i metodi che ricevono un ID
 * lanciano {@link RequestNotFoundException} se la richiesta non esiste; i metodi {@code mark...}
 * lanciano {@link InvalidTransitionException} se il passaggio non è ammesso
 * (vedi {@link RequestStatus}).
 */
public interface RequestService {

    /**
     * Registra una richiesta in stato RICEVUTA e pubblica {@link RequestReceived}.
     *
     * @return l'ID della nuova richiesta, oppure vuoto se il messaggio era già registrato
     *         (stesso canale e stesso ID del messaggio): in quel caso non viene pubblicato nulla
     */
    Optional<UUID> register(NewRequest request);

    Request find(UUID requestId);

    /** Tutte le richieste, per il monitoraggio. */
    List<Request> findAll();

    /** Passaggi di una richiesta, dal più vecchio. */
    List<RequestLogEntry> history(UUID requestId);

    /** Passa a ESTRATTA e pubblica {@link RequestExtracted}. */
    void markExtracted(UUID requestId, String extractedText);

    /** Passa a INTERPRETATA e pubblica {@link RequestInterpreted}. */
    void markInterpreted(UUID requestId, String orderJson);

    /** Passa a VALIDATA e pubblica {@link RequestValidated}. */
    void markValidated(UUID requestId);

    /** Passa a INOLTRATA. */
    void markForwarded(UUID requestId);

    /**
     * Passa a NON_RIUSCITA. Ammesso fino a INTERPRETATA: per gli errori di inoltro si usa
     * {@link #markForwardingFailed}.
     */
    void markFailed(UUID requestId, String reason);

    /** Passa a INOLTRO_FALLITO: l'ordine resta salvato e l'inoltro si può ritentare. */
    void markForwardingFailed(UUID requestId, String reason);
}
