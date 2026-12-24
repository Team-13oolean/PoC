package io.app.core;

import java.util.UUID;

/** C'è qualcosa da inoltrare: un esito è VALIDATED, appena prodotto o rimesso in coda. */
public record RequestValidated(UUID requestId) {
}
