package io.app.core;

import java.util.UUID;

/** Passaggio di stato non ammesso. */
public class InvalidTransitionException extends RuntimeException {

    public InvalidTransitionException(UUID requestId, RequestStatus from, RequestStatus to) {
        super("Richiesta " + requestId + ": passaggio non ammesso da " + from + " a " + to);
    }
}
