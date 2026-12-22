package io.app.core;

import java.util.UUID;

/** Richiesta con ordine validato (VALIDATA). */
public record RequestValidated(UUID requestId) {
}
