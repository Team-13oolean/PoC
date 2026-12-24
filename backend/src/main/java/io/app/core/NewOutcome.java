package io.app.core;

import java.util.List;
import java.util.Objects;

/**
 * Un esito prodotto dalla Validazione, ancora da salvare: l'ID lo assegna il core.
 *
 * @param json     JSON finale, {@code null} per ALTRO e quando non ci sono dati utili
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
        if (status == OutcomeStatus.INOLTRATA || status == OutcomeStatus.INOLTRO_FALLITO) {
            throw new IllegalArgumentException("La Validazione non può produrre un esito " + status);
        }
        if (status == OutcomeStatus.VALIDATA && json == null) {
            throw new IllegalArgumentException("Un esito VALIDATA richiede il JSON");
        }
        if (type == OutcomeType.ALTRO && json != null) {
            throw new IllegalArgumentException("Un esito ALTRO non ha JSON");
        }
    }
}
