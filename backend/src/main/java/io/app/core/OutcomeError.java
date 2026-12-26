package io.app.core;

import java.util.Objects;

/**
 * Un problema trovato dalla Validazione.
 *
 * @param field   campo interessato, es. {@code quantita}
 * @param row     riga dell'ordine, {@code null} se l'errore non riguarda una riga
 * @param code    codice dell'errore, scelto dalla Validazione
 * @param message descrizione leggibile
 * @param value   valore letto, {@code null} se il dato manca
 */
public record OutcomeError(
    String field,
    Integer row,
    String code,
    String message,
    String value) {

    public OutcomeError {
        Objects.requireNonNull(field, "field");
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(message, "message");
    }
}
