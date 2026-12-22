package io.app.core;

import java.util.UUID;

/** Richiesta registrata (RICEVUTA). */
public record RequestReceived(UUID requestId) {
}
