package io.app.shared;

import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Risultato della validazione: da uno a tre per richiesta.
 *
 * @param json     {@code null} se l'esito non prevede un JSON
 * @param warnings avvisi per chi legge: non cambiano lo stato
 */
public record Outcome(
        OutcomeType type,
        OutcomeStatus status,
        JsonNode json,
        List<OutcomeError> errors,
        List<String> warnings) {
}
