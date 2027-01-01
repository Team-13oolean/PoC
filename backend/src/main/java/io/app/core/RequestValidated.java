package io.app.core;

import java.util.UUID;

/** Richiesta validata (VALIDATED), da inoltrare: per la prima volta o per un nuovo tentativo. */
public record RequestValidated(UUID requestId) {
}
