package io.app.core;

import java.util.List;
import java.util.Objects;

/**
 * Risultato della Validazione. Ogni richiesta ne ha uno solo, perché di ogni messaggio si elabora
 * una sola intenzione principale (R34-F-O).
 *
 * @param json     JSON finale, {@code null} per OTHER
 * @param errors   problemi trovati, lista vuota se non ce ne sono
 * @param warnings avvisi, per esempio le parti del messaggio non elaborate
 */
public record Outcome(
        OutcomeType type,
        String json,
        List<OutcomeError> errors,
        List<String> warnings) {

    public Outcome {
        Objects.requireNonNull(type, "type");
        errors = List.copyOf(errors);
        warnings = List.copyOf(warnings);
        if (type == OutcomeType.OTHER && json != null) {
            throw new IllegalArgumentException("Un esito OTHER non ha JSON");
        }
    }
}
