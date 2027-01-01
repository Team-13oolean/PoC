package io.app.core;

import java.time.Instant;

/**
 * Un passaggio nella storia di una richiesta.
 *
 * @param from   stato precedente, {@code null} alla registrazione
 * @param detail motivo dell'errore, {@code null} se il passaggio non è un errore
 */
public record RequestLogEntry(
    Instant at,
    RequestStatus from,
    RequestStatus to,
    String detail) {
}
