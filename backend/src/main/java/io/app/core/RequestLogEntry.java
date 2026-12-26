package io.app.core;

import java.time.Instant;

/**
 * Un passaggio nella storia di una richiesta.
 *
 * @param from   stato precedente, {@code null} alla registrazione
 * @param detail motivo dell'errore o altra nota, può essere {@code null}
 */
public record RequestLogEntry(
    Instant at,
    RequestStatus from,
    RequestStatus to,
    String detail) {
}
