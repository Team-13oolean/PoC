package io.app.core;

import java.util.List;
import java.util.Objects;

/**
 * Un esito prodotto dalla Validazione, ancora da salvare: l'ID lo assegna il core.
 *
 * @param json     JSON finale, {@code null} per OTHER e quando non ci sono dati utili
 * @param errors   problemi trovati, lista vuota se non ce ne sono
 * @param warnings avvisi: non cambiano lo stato
 */
public record NewOutcome(
    OutcomeType type,
    OutcomeStatus status,
    String json,
    List<OutcomeError> errors,
    List<String> warnings) {

    public NewOutcome {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(status, "status");
        errors = List.copyOf(errors);
        warnings = List.copyOf(warnings);
        if (status == OutcomeStatus.FORWARDED || status == OutcomeStatus.FORWARDING_FAILED) {
            throw new IllegalArgumentException("La Validazione non può produrre un esito " + status);
        }
        if (status == OutcomeStatus.VALIDATED && json == null) {
            throw new IllegalArgumentException("Un esito VALIDATED richiede il JSON");
        }
        if (type == OutcomeType.OTHER && json != null) {
            throw new IllegalArgumentException("Un esito OTHER non ha JSON");
        }
    }
}
