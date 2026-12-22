package io.app.core;

import java.util.UUID;

/** Nessuna richiesta con l'ID indicato. */
public class RequestNotFoundException extends RuntimeException {

    public RequestNotFoundException(UUID requestId) {
        super("Richiesta non trovata: " + requestId);
    }
}
