package io.app.core;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Unico punto di accesso alle richieste per tutti i moduli.
 *
 * <p>Ogni metodo {@code mark...}, come {@link #retryForwarding}, salva e cambia lo stato in
 * un'unica transazione. L'eventuale evento raggiunge i moduli solo dopo il salvataggio. Tutti i
 * metodi che ricevono l'ID di una richiesta lanciano {@link RequestNotFoundException} se non
 * esiste; i metodi {@code mark...} lanciano {@link InvalidTransitionException} se il passaggio non
 * è ammesso (vedi {@link RequestStatus}).
 */
public interface RequestService {

    /**
     * Registra una richiesta in stato RECEIVED e pubblica {@link RequestReceived}.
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

    /** Passa a EXTRACTED e pubblica {@link RequestExtracted}. Il testo è già anonimizzato. */
    void markExtracted(UUID requestId, String extractedText);

    /** Passa a INTERPRETED e pubblica {@link RequestInterpreted}. */
    void markInterpreted(UUID requestId, String interpretationJson);

    /**
     * Salva il risultato della Validazione, passa a VALIDATED e pubblica {@link RequestValidated}.
     *
     * @throws IllegalArgumentException se manca il JSON da inoltrare
     */
    void markValidated(UUID requestId, Outcome outcome);

    /**
     * Salva il risultato della Validazione e passa a NEEDS_REVIEW: i dati sono utili ma incompleti o
     * dubbi, quindi la richiesta non si inoltra e aspetta una persona.
     */
    void markNeedsReview(UUID requestId, Outcome outcome);

    /**
     * Passa a FAILED: non ci sono dati utili o c'è un errore non recuperabile. Ammesso fino a
     * INTERPRETED: per gli errori di inoltro si usa {@link #markForwardingFailed}.
     *
     * @param reason motivo, con l'elemento che ha causato il problema
     */
    void markFailed(UUID requestId, String reason);

    /** Passa a FORWARDED e conta il tentativo. */
    void markForwarded(UUID requestId);

    /**
     * Passa a FORWARDING_FAILED e conta il tentativo. I dati restano salvati e si ritenta con
     * {@link #retryForwarding}.
     */
    void markForwardingFailed(UUID requestId, String reason);

    /**
     * Nuovo tentativo di inoltro: riporta la richiesta da FORWARDING_FAILED a VALIDATED e pubblica
     * {@link RequestValidated}, così l'Integrazione la invia di nuovo.
     *
     * @param maxAttempts massimo di invii, compreso il primo
     * @return falso se l'inoltro non è fallito o i tentativi sono finiti: in quel caso non cambia e
     *         non pubblica nulla
     */
    boolean retryForwarding(UUID requestId, int maxAttempts);
}
