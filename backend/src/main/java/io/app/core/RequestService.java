package io.app.core;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Unico punto di accesso alle richieste per tutti i moduli.
 *
 * <p>Ogni metodo {@code mark...}, come {@link #retryForwarding}, salva e cambia lo stato in
 * un'unica transazione.
 * L'eventuale evento raggiunge i moduli solo dopo il salvataggio. Tutti i metodi che ricevono l'ID
 * di una richiesta lanciano {@link RequestNotFoundException} se non esiste; i metodi
 * {@code mark...} lanciano {@link InvalidTransitionException} se il passaggio non è ammesso
 * (vedi {@link RequestStatus}).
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

    /**
     * Salva il risultato dell'Interpretazione, passa a INTERPRETED e pubblica
     * {@link RequestInterpreted}. Su una richiesta già interpretata o validata è una
     * rielaborazione: sostituisce il risultato ed elimina gli esiti precedenti. Non è ammessa se per
     * un esito è già stato tentato l'inoltro.
     */
    void markInterpreted(UUID requestId, String interpretationJson);

    /**
     * Salva gli esiti, da uno a tre. Ammesso solo da INTERPRETED: per sostituire degli esiti si
     * ripassa da {@link #markInterpreted}. La richiesta passa allo stato dato da
     * {@link RequestStatus#fromOutcomes}; se è VALIDATED pubblica {@link RequestValidated}.
     *
     * @throws IllegalArgumentException se gli esiti sono zero o più di tre
     */
    void markValidated(UUID requestId, List<NewOutcome> outcomes);

    /**
     * Segna inoltrato un esito, conta il tentativo e ricalcola lo stato della richiesta.
     *
     * @throws IllegalArgumentException   se la richiesta non ha quell'esito
     * @throws InvalidTransitionException se quell'esito non è da inoltrare
     */
    void markForwarded(UUID requestId, UUID outcomeId);

    /**
     * Passa l'intera richiesta a FAILED. Ammesso fino a INTERPRETED: per gli errori di
     * inoltro si usa {@link #markForwardingFailed}.
     */
    void markFailed(UUID requestId, String reason);

    /**
     * Segna fallito l'inoltro di un esito, conta il tentativo e passa la richiesta a
     * FORWARDING_FAILED. L'esito resta salvato e si ritenta con {@link #retryForwarding}.
     *
     * @throws IllegalArgumentException   se la richiesta non ha quell'esito
     * @throws InvalidTransitionException se quell'esito non è da inoltrare
     */
    void markForwardingFailed(UUID requestId, UUID outcomeId, String reason);

    /**
     * Nuovo tentativo di inoltro: riporta a VALIDATED gli esiti FORWARDING_FAILED che hanno ancora
     * tentativi (vedi {@link Outcome#canBeRetried}), ricalcola lo stato della richiesta e pubblica
     * {@link RequestValidated}, così l'integrazione li invia di nuovo. Contatore e motivo restano.
     *
     * @param maxAttempts massimo di invii, compreso il primo
     * @return falso se non c'era nulla da ritentare: in quel caso non cambia e non pubblica nulla
     */
    boolean retryForwarding(UUID requestId, int maxAttempts);
}
