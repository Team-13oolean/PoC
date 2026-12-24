package io.app.core;

import java.util.UUID;

/** Passaggio di stato non ammesso, di una richiesta o di un suo esito. */
public class InvalidTransitionException extends RuntimeException {

    public InvalidTransitionException(UUID requestId, RequestStatus from, RequestStatus to) {
        super("Richiesta " + requestId + ": passaggio non ammesso da " + from + " a " + to);
    }

    public InvalidTransitionException(
            UUID requestId, UUID outcomeId, OutcomeStatus from, OutcomeStatus to) {
        super("Richiesta " + requestId + ", esito " + outcomeId + ": passaggio non ammesso da "
                + from + " a " + to);
    }
}
