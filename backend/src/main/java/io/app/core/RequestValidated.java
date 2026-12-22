package io.app.core;

import java.util.UUID;

/** Richiesta con ordine validato (VALIDATED). */
public record RequestValidated(UUID requestId) {
}
